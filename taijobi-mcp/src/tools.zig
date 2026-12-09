//! The six tools: lookup_word, split_sentence, search_words, get_word,
//! add_word, remove_word. Facts come from the dictionaries through
//! libtaijobi (the same exports the Android app calls); the word list is the
//! Eigenheim folder of per-device JSONL files, merged by libtaijobi. This
//! process only ever appends to its own file, `<device>.jsonl`.

const std = @import("std");
const json = std.json;
const Value = json.Value;
const ObjectMap = json.ObjectMap;
const Allocator = std.mem.Allocator;
const Io = std.Io;
const text = @import("text.zig");

extern fn hanzi_reset_alloc() void;
extern fn hanzi_search(ptr: [*]const u8, len: usize) ?[*]const u8;
extern fn hanzi_split_sentence(ptr: [*]const u8, len: usize) ?[*]const u8;
extern fn hanzi_split_compound(ptr: [*]const u8, len: usize) ?[*]const u8;
extern fn hanzi_decompose(ptr: [*]const u8, len: usize) ?[*]const u8;
extern fn hanzi_words_merge(ptr: [*]const u8, len: usize) ?[*]const u8;

const Export = *const fn ([*]const u8, usize) callconv(.c) ?[*]const u8;

pub const Ctx = struct {
    io: Io,
    /// Per-request arena: everything here is freed when the request ends.
    a: Allocator,
    words_dir: []const u8,
    device: []const u8,
    /// Loaded dictionaries, for "nothing found" answers.
    dictionaries: []const []const u8,
};

pub const Outcome = struct {
    text: []const u8,
    is_error: bool = false,
};

const LANGS = [_][]const u8{ "zh", "de", "en", "tr" };
const MAX_INPUT = 4000;

pub const TOOLS_JSON =
    \\{"tools":[
    \\{"name":"lookup_word","title":"Look up a word","description":"Look a word up in the user's dictionaries: CC-CEDICT (Chinese), Wiktionary German, English and Turkish. Returns the entries, a German compound split when the word isn't in the German dictionary, the parts of each Chinese character, and whether the word is already in the user's word list. Pinyin, meanings and splits must come from this result, never from your own knowledge.","inputSchema":{"type":"object","properties":{"word":{"type":"string","description":"A word, Chinese characters, or pinyin."}},"required":["word"],"additionalProperties":false},"annotations":{"readOnlyHint":true,"openWorldHint":false}},
    \\{"name":"split_sentence","title":"Split a sentence into words","description":"Split text into tokens. Chinese is split by longest match against CC-CEDICT, with pinyin and English for each word found; other scripts are split at spaces and punctuation.","inputSchema":{"type":"object","properties":{"text":{"type":"string"}},"required":["text"],"additionalProperties":false},"annotations":{"readOnlyHint":true,"openWorldHint":false}},
    \\{"name":"search_words","title":"Search the word list","description":"Search the user's saved words by the word, the sentence it was found in, or the source (a book, site or app). Newest first. With no query, lists the newest words.","inputSchema":{"type":"object","properties":{"query":{"type":"string"},"lang":{"type":"string","description":"zh, de, en or tr"},"limit":{"type":"integer","minimum":1,"maximum":500,"default":50}},"additionalProperties":false},"annotations":{"readOnlyHint":true,"openWorldHint":false}},
    \\{"name":"get_word","title":"Get a saved word","description":"One saved word with every sentence it was found in, their sources, and its dictionary entry.","inputSchema":{"type":"object","properties":{"word":{"type":"string"},"lang":{"type":"string","description":"zh, de, en or tr; needed only when the word is saved in more than one language"}},"required":["word"],"additionalProperties":false},"annotations":{"readOnlyHint":true,"openWorldHint":false}},
    \\{"name":"add_word","title":"Save a word","description":"Save a word to the user's word list, with the sentence it was found in and where. Saving a word again adds another sentence. The language comes from the dictionary that has the word; pass lang when the word is in more than one dictionary or in none.","inputSchema":{"type":"object","properties":{"word":{"type":"string"},"lang":{"type":"string","description":"zh, de, en or tr"},"sentence":{"type":"string","description":"The sentence the word was found in, verbatim."},"source":{"type":"object","description":"Where the sentence is from.","properties":{"name":{"type":"string","description":"Book, article or app name."},"page":{"type":"integer","minimum":1},"url":{"type":"string"},"kind":{"type":"string","enum":["file","web","app"]}},"required":["name"],"additionalProperties":false}},"required":["word"],"additionalProperties":false},"annotations":{"readOnlyHint":false,"destructiveHint":false,"idempotentHint":false,"openWorldHint":false}},
    \\{"name":"remove_word","title":"Remove a saved word","description":"Remove a word from the user's word list (on every device, through the synced folder).","inputSchema":{"type":"object","properties":{"word":{"type":"string"},"lang":{"type":"string","description":"zh, de, en or tr; needed only when the word is saved in more than one language"}},"required":["word"],"additionalProperties":false},"annotations":{"readOnlyHint":false,"destructiveHint":true,"idempotentHint":true,"openWorldHint":false}}
    \\]}
;

/// Run a tool. Null when there is no tool by that name.
pub fn run(c: Ctx, name: []const u8, args: ?ObjectMap) !?Outcome {
    if (eql(name, "lookup_word")) return try lookupWord(c, args);
    if (eql(name, "split_sentence")) return try splitSentence(c, args);
    if (eql(name, "search_words")) return try searchWords(c, args);
    if (eql(name, "get_word")) return try getWord(c, args);
    if (eql(name, "add_word")) return try addWord(c, args);
    if (eql(name, "remove_word")) return try removeWord(c, args);
    return null;
}

// --- tools ---

fn lookupWord(c: Ctx, args: ?ObjectMap) !Outcome {
    const word = try wordArg(c, args, "word") orelse return argError(c, "word");
    const low = try text.lower(c.a, word);
    const cjk = text.hasCjk(word);
    const found = (try call(c.a, &hanzi_search, word)) orelse return fail(c, "The dictionary search failed.");
    const umlaut = strField(found, "umlaut");
    const low_umlaut = if (umlaut) |u| try text.lower(c.a, u) else null;
    const words = try loadWords(c);

    var out: Io.Writer.Allocating = .init(c.a);
    var s: json.Stringify = .{ .writer = &out.writer };
    try s.beginObject();
    try s.objectField("query");
    try s.write(word);
    if (umlaut) |u| {
        try s.objectField("umlaut");
        try s.write(u);
    }
    try s.objectField("results");
    try s.beginObject();
    var any = false;
    var de_exact = false;
    for (LANGS) |lang| {
        const q = if (eql(lang, "de") and low_umlaut != null) low_umlaut.? else low;
        const picked = try pick(c.a, lang, arrField(found, lang), q);
        if (picked.items.len == 0) continue;
        any = true;
        if (eql(lang, "de") and picked.exact) de_exact = true;
        try s.objectField(lang);
        try writeArray(&s, picked.items);
    }
    try s.endObject();

    // Saved in the word list, in any of the languages?
    try s.objectField("saved");
    try s.beginArray();
    for (LANGS) |lang| {
        const id = try text.wordId(c.a, lang, if (eql(lang, "de") and umlaut != null) umlaut.? else word);
        const w = findWord(words, id) orelse continue;
        try s.beginObject();
        try s.objectField("id");
        try s.write(id);
        try s.objectField("word");
        try s.write(strField(w, "word") orelse word);
        try s.objectField("found_in");
        try s.write(arrField(w, "sightings").len);
        try s.endObject();
    }
    try s.endArray();

    if (!cjk and !de_exact and std.mem.indexOfScalar(u8, word, ' ') == null) {
        if (try call(c.a, &hanzi_split_compound, word)) |split| {
            const parts = arrField(split, "parts");
            if (parts.len >= 2) {
                try s.objectField("compound");
                try writeArray(&s, parts);
            }
        }
    }

    if (cjk) {
        const view = try std.unicode.Utf8View.init(word);
        var it = view.iterator();
        var n: usize = 0;
        var opened = false;
        while (it.nextCodepointSlice()) |ch| : (n += 1) {
            if (n == 8) break;
            const d = (try call(c.a, &hanzi_decompose, ch)) orelse continue;
            if (!opened) {
                try s.objectField("characters");
                try s.beginArray();
                opened = true;
            }
            try s.write(d);
        }
        if (opened) try s.endArray();
    }

    if (!any) {
        try s.objectField("dictionaries");
        try s.write(c.dictionaries);
    }
    try s.endObject();
    return .{ .text = out.written() };
}

fn splitSentence(c: Ctx, args: ?ObjectMap) !Outcome {
    const input = try wordArg(c, args, "text") orelse return argError(c, "text");
    const tokens = (try call(c.a, &hanzi_split_sentence, input)) orelse
        return fail(c, "The text is too long to split; send one sentence at a time.");
    if (tokens != .array) return fail(c, "The split failed.");

    var out: Io.Writer.Allocating = .init(c.a);
    var s: json.Stringify = .{ .writer = &out.writer };
    try s.beginObject();
    try s.objectField("tokens");
    try s.beginArray();
    for (tokens.array.items) |tok| {
        const t = strField(tok, "t") orelse continue;
        const kind = strField(tok, "k") orelse "other";
        try s.beginObject();
        try s.objectField("t");
        try s.write(t);
        if (!eql(kind, "other")) {
            try s.objectField("k");
            try s.write(kind);
        }
        const hit = if (tok.object.get("hit")) |h| h == .bool and h.bool else false;
        if (eql(kind, "zh") and hit) {
            if (try call(c.a, &hanzi_search, t)) |found| {
                const p = try pick(c.a, "zh", arrField(found, "zh"), t);
                if (p.exact and p.items.len > 0) {
                    try s.objectField("pinyin");
                    try s.write(strField(p.items[0], "pinyin") orelse "");
                    try s.objectField("english");
                    try s.write(strField(p.items[0], "english") orelse "");
                }
            }
        }
        try s.endObject();
    }
    try s.endArray();
    try s.endObject();
    return .{ .text = out.written() };
}

fn searchWords(c: Ctx, args: ?ObjectMap) !Outcome {
    const query = if (argStr(args, "query")) |q| try text.lower(c.a, text.trim(q)) else "";
    const lang = argStr(args, "lang");
    const limit: usize = @intCast(std.math.clamp(argInt(args, "limit") orelse 50, 1, 500));
    const words = try loadWords(c);

    var out: Io.Writer.Allocating = .init(c.a);
    var s: json.Stringify = .{ .writer = &out.writer };
    try s.beginObject();
    try s.objectField("words");
    try s.beginArray();
    var total: usize = 0;
    for (words.list) |w| {
        if (lang) |l| if (!eql(strField(w, "lang") orelse "", l)) continue;
        if (query.len > 0 and !try matches(c.a, w, query)) continue;
        total += 1;
        if (total > limit) continue;
        const sights = arrField(w, "sightings");
        try s.beginObject();
        try s.objectField("word");
        try s.write(strField(w, "word") orelse "");
        try s.objectField("lang");
        try s.write(strField(w, "lang") orelse "");
        try s.objectField("found_in");
        try s.write(sights.len);
        try s.objectField("changed");
        try writeDate(&s, intField(w, "t"));
        if (sights.len > 0) {
            try s.objectField("sentence");
            try s.write(strField(sights[0], "sentence") orelse "");
            if (sights[0].object.get("src")) |src| {
                try s.objectField("source");
                try s.write(src);
            }
        }
        try s.endObject();
    }
    try s.endArray();
    try s.objectField("total");
    try s.write(total);
    if (words.skipped > 0) {
        try s.objectField("unreadable_lines");
        try s.write(words.skipped);
    }
    try s.endObject();
    return .{ .text = out.written() };
}

fn getWord(c: Ctx, args: ?ObjectMap) !Outcome {
    const word = try wordArg(c, args, "word") orelse return argError(c, "word");
    const words = try loadWords(c);
    const hits = try saved(c, words, word, argStr(args, "lang"));
    if (hits.len == 0) return fail(c, try std.fmt.allocPrint(c.a, "\"{s}\" is not in the word list.", .{word}));

    var out: Io.Writer.Allocating = .init(c.a);
    var s: json.Stringify = .{ .writer = &out.writer };
    try s.beginObject();
    try s.objectField("words");
    try s.beginArray();
    for (hits) |w| {
        const lang = strField(w, "lang") orelse "";
        try s.beginObject();
        for (w.object.keys(), w.object.values()) |k, v| {
            if (eql(k, "t")) {
                try s.objectField("changed");
                try writeDate(&s, if (v == .integer) v.integer else 0);
                continue;
            }
            if (eql(k, "sightings")) continue;
            try s.objectField(k);
            try s.write(v);
        }
        try s.objectField("sightings");
        try s.beginArray();
        for (arrField(w, "sightings")) |sight| {
            try s.beginObject();
            try s.objectField("sentence");
            try s.write(strField(sight, "sentence") orelse "");
            if (sight.object.get("src")) |src| {
                try s.objectField("source");
                try s.write(src);
            }
            try s.objectField("saved");
            try writeDate(&s, intField(sight, "t"));
            try s.endObject();
        }
        try s.endArray();
        if (try call(c.a, &hanzi_search, strField(w, "word") orelse word)) |found| {
            const p = try pick(c.a, lang, arrField(found, lang), try text.lower(c.a, strField(w, "word") orelse word));
            if (p.exact) {
                try s.objectField("dictionary");
                try writeArray(&s, p.items);
            }
        }
        try s.endObject();
    }
    try s.endArray();
    try s.endObject();
    return .{ .text = out.written() };
}

fn addWord(c: Ctx, args: ?ObjectMap) !Outcome {
    const word = try wordArg(c, args, "word") orelse return argError(c, "word");
    const lang = if (argStr(args, "lang")) |l| blk: {
        if (!validLang(l)) return fail(c, "lang must be a short language code such as zh, de, en or tr.");
        break :blk l;
    } else switch (try langOf(c, word)) {
        .one => |l| l,
        .none => return fail(c, try std.fmt.allocPrint(c.a, "\"{s}\" is in none of the dictionaries; pass lang to save it anyway.", .{word})),
        .many => |list| return fail(c, try std.fmt.allocPrint(c.a, "\"{s}\" is in the {s} dictionaries; pass lang.", .{ word, list })),
    };
    const sentence = if (argStr(args, "sentence")) |sn| text.trim(sn) else "";
    if (sentence.len > MAX_INPUT) return fail(c, "The sentence is too long.");
    const src: ?ObjectMap = if (args) |o| (if (o.get("source")) |v| (if (v == .object) v.object else null) else null) else null;
    if (src) |o| if (strField(.{ .object = o }, "name") == null) return argError(c, "source.name");

    const words = try loadWords(c);
    const id = try text.wordId(c.a, lang, word);
    const existing = findWord(words, id);
    var t = @max(nowMs(c.io), words.max_t + 1);

    var lines: Io.Writer.Allocating = .init(c.a);
    if (existing == null) {
        // New (or removed earlier): write the word. An existing word keeps the
        // spelling it was saved with; only the sentence is added.
        try writeLine(&lines.writer, "w", id, t, struct {
            word: []const u8,
            lang: []const u8,
            fn set(self: @This(), s: *json.Stringify) !void {
                try s.objectField("word");
                try s.write(self.word);
                try s.objectField("lang");
                try s.write(self.lang);
                try s.objectField("deleted");
                try s.write(false);
            }
        }{ .word = word, .lang = lang });
        t += 1;
    }
    if (sentence.len > 0) {
        var sid: [36]u8 = undefined;
        text.uuid(c.io, &sid);
        const at = try text.findAt(c.a, sentence, word);
        try writeLine(&lines.writer, "s", &sid, t, struct {
            w: []const u8,
            sentence: []const u8,
            at: ?[2]usize,
            src: ?ObjectMap,
            fn set(self: @This(), s: *json.Stringify) !void {
                try s.objectField("w");
                try s.write(self.w);
                try s.objectField("sentence");
                try s.write(self.sentence);
                if (self.at) |pos| {
                    try s.objectField("at");
                    try s.write(pos);
                }
                if (self.src) |o| try writeSource(s, o);
            }
        }{ .w = id, .sentence = sentence, .at = at, .src = src });
    }
    if (lines.written().len == 0) {
        return .{ .text = try std.fmt.allocPrint(c.a, "{{\"id\":\"{s}\",\"new\":false,\"note\":\"Already saved; pass a sentence to add where it was found.\"}}", .{id}) };
    }
    try appendOwn(c, lines.written());

    var out: Io.Writer.Allocating = .init(c.a);
    var s: json.Stringify = .{ .writer = &out.writer };
    try s.beginObject();
    try s.objectField("id");
    try s.write(id);
    try s.objectField("new");
    try s.write(existing == null);
    try s.objectField("found_in");
    try s.write((if (existing) |e| arrField(e, "sightings").len else 0) + @intFromBool(sentence.len > 0));
    try s.endObject();
    return .{ .text = out.written() };
}

fn removeWord(c: Ctx, args: ?ObjectMap) !Outcome {
    const word = try wordArg(c, args, "word") orelse return argError(c, "word");
    const words = try loadWords(c);
    const hits = try saved(c, words, word, argStr(args, "lang"));
    if (hits.len == 0) return fail(c, try std.fmt.allocPrint(c.a, "\"{s}\" is not in the word list.", .{word}));
    if (hits.len > 1) return fail(c, try std.fmt.allocPrint(c.a, "\"{s}\" is saved in more than one language; pass lang.", .{word}));
    const id = strField(hits[0], "id") orelse return fail(c, "The saved word has no id.");

    var lines: Io.Writer.Allocating = .init(c.a);
    try writeLine(&lines.writer, "w", id, @max(nowMs(c.io), words.max_t + 1), struct {
        fn set(_: @This(), s: *json.Stringify) !void {
            try s.objectField("deleted");
            try s.write(true);
        }
    }{});
    try appendOwn(c, lines.written());
    return .{ .text = try std.fmt.allocPrint(c.a, "{{\"removed\":\"{s}\"}}", .{id}) };
}

// --- the word list ---

const Words = struct {
    list: []const Value = &.{},
    max_t: i64 = 0,
    skipped: i64 = 0,
};

/// Read and merge every `*.jsonl` in the words folder. Read on every call:
/// Eigenheim changes the other devices' files underneath us.
fn loadWords(c: Ctx) !Words {
    var dir = Io.Dir.openDirAbsolute(c.io, c.words_dir, .{ .iterate = true }) catch |err| switch (err) {
        error.FileNotFound => return .{},
        else => return err,
    };
    defer dir.close(c.io);
    var names: std.ArrayList([]const u8) = .empty;
    var it = dir.iterate();
    while (try it.next(c.io)) |e| {
        if ((e.kind != .file and e.kind != .sym_link) or !std.mem.endsWith(u8, e.name, ".jsonl")) continue;
        try names.append(c.a, try c.a.dupe(u8, e.name));
    }
    std.mem.sort([]const u8, names.items, {}, lessThan);

    var frame: std.ArrayList(u8) = .empty;
    for (names.items) |n| {
        const data = try dir.readFileAlloc(c.io, n, c.a, .limited(256 << 20));
        try chunk(c.a, &frame, n);
        try chunk(c.a, &frame, data);
    }
    const m = (try call(c.a, &hanzi_words_merge, frame.items)) orelse return error.MergeFailed;
    return .{
        .list = arrField(m, "words"),
        .max_t = intField(m, "max_t"),
        .skipped = intField(m, "skipped"),
    };
}

fn chunk(a: Allocator, out: *std.ArrayList(u8), b: []const u8) !void {
    var len: [4]u8 = undefined;
    std.mem.writeInt(u32, &len, @intCast(b.len), .little);
    try out.appendSlice(a, &len);
    try out.appendSlice(a, b);
}

fn findWord(words: Words, id: []const u8) ?Value {
    for (words.list) |w| if (eql(strField(w, "id") orelse "", id)) return w;
    return null;
}

/// Saved words spelled `word`, in `lang` or in any language.
fn saved(c: Ctx, words: Words, word: []const u8, lang: ?[]const u8) ![]const Value {
    var out: std.ArrayList(Value) = .empty;
    for (words.list) |w| {
        const l = strField(w, "lang") orelse continue;
        if (lang) |want| if (!eql(l, want)) continue;
        if (eql(strField(w, "id") orelse "", try text.wordId(c.a, l, word))) try out.append(c.a, w);
    }
    return out.items;
}

fn matches(a: Allocator, w: Value, query: []const u8) !bool {
    if (contains(try text.lower(a, strField(w, "word") orelse ""), query)) return true;
    for (arrField(w, "sightings")) |sight| {
        if (contains(try text.lower(a, strField(sight, "sentence") orelse ""), query)) return true;
        if (sight.object.get("src")) |src| {
            if (contains(try text.lower(a, strField(src, "name") orelse ""), query)) return true;
            if (contains(try text.lower(a, strField(src, "url") orelse ""), query)) return true;
        }
    }
    return false;
}

/// One JSONL change line: `{"k":…,"id":…,"t":…,"set":{…}}\n`.
fn writeLine(w: *Io.Writer, kind: []const u8, id: []const u8, t: i64, set: anytype) !void {
    var s: json.Stringify = .{ .writer = w };
    try s.beginObject();
    try s.objectField("k");
    try s.write(kind);
    try s.objectField("id");
    try s.write(id);
    try s.objectField("t");
    try s.write(t);
    try s.objectField("set");
    try s.beginObject();
    try set.set(&s);
    try s.endObject();
    try s.endObject();
    try w.writeByte('\n');
}

/// The source, in the app's shape: `{kind, name, page?, url?}`.
fn writeSource(s: *json.Stringify, o: ObjectMap) !void {
    const v: Value = .{ .object = o };
    const url = strField(v, "url");
    const page = if (o.get("page")) |p| (if (p == .integer and p.integer > 0) p.integer else null) else null;
    const kind = strField(v, "kind") orelse if (url != null) "web" else "file";
    try s.objectField("src");
    try s.beginObject();
    try s.objectField("kind");
    try s.write(kind);
    try s.objectField("name");
    try s.write(strField(v, "name") orelse "");
    if (page) |p| {
        try s.objectField("page");
        try s.write(p);
    }
    if (url) |u| {
        try s.objectField("url");
        try s.write(u);
    }
    try s.endObject();
}

/// Append to this device's own file in one write, so a sync never sees half
/// a save. A torn last line (a crash mid-write) gets its newline first.
fn appendOwn(c: Ctx, bytes: []const u8) !void {
    try Io.Dir.cwd().createDirPath(c.io, c.words_dir);
    var dir = try Io.Dir.openDirAbsolute(c.io, c.words_dir, .{});
    defer dir.close(c.io);
    const name = try std.fmt.allocPrint(c.a, "{s}.jsonl", .{c.device});
    const f = try dir.createFile(c.io, name, .{ .truncate = false, .read = true });
    defer f.close(c.io);
    const end = try f.length(c.io);
    var data = bytes;
    if (end > 0) {
        var last: [1]u8 = undefined;
        _ = try f.readPositionalAll(c.io, &last, end - 1);
        if (last[0] != '\n') data = try std.mem.concat(c.a, u8, &.{ "\n", bytes });
    }
    try f.writePositionalAll(c.io, data, end);
}

// --- dictionaries ---

const Picked = struct {
    items: []const Value,
    exact: bool,
};

fn writeArray(s: *json.Stringify, items: []const Value) !void {
    try s.beginArray();
    for (items) |e| try s.write(e);
    try s.endArray();
}

/// The entries whose headword is `low` (lowercased); if none, the first
/// three, so a near miss still shows something.
fn pick(a: Allocator, lang: []const u8, entries: []const Value, low: []const u8) !Picked {
    var exact: std.ArrayList(Value) = .empty;
    for (entries) |e| {
        if (try isHeadword(a, lang, e, low)) try exact.append(a, e);
    }
    if (exact.items.len > 0) return .{ .items = exact.items, .exact = true };
    return .{ .items = entries[0..@min(entries.len, 3)], .exact = false };
}

fn isHeadword(a: Allocator, lang: []const u8, e: Value, low: []const u8) !bool {
    const fields: []const []const u8 = if (eql(lang, "zh")) &.{ "simplified", "traditional" } else &.{"word"};
    for (fields) |f| {
        const h = strField(e, f) orelse continue;
        if (eql(try text.lower(a, h), low)) return true;
    }
    return false;
}

const LangOf = union(enum) {
    one: []const u8,
    none,
    /// "German and English"
    many: []const u8,
};

/// Which dictionary has `word` as a headword.
fn langOf(c: Ctx, word: []const u8) !LangOf {
    if (text.hasCjk(word)) return .{ .one = "zh" };
    const found = (try call(c.a, &hanzi_search, word)) orelse return .none;
    const low = try text.lower(c.a, word);
    var hits: std.ArrayList([]const u8) = .empty;
    for ([_][]const u8{ "de", "en", "tr" }) |lang| {
        for (arrField(found, lang)) |e| if (try isHeadword(c.a, lang, e, low)) {
            try hits.append(c.a, lang);
            break;
        };
    }
    return switch (hits.items.len) {
        0 => .none,
        1 => .{ .one = hits.items[0] },
        else => blk: {
            var names: std.ArrayList(u8) = .empty;
            for (hits.items, 0..) |l, i| {
                if (i > 0) try names.appendSlice(c.a, if (i + 1 == hits.items.len) " and " else ", ");
                try names.appendSlice(c.a, langName(l));
            }
            break :blk .{ .many = names.items };
        },
    };
}

fn langName(l: []const u8) []const u8 {
    if (eql(l, "de")) return "German";
    if (eql(l, "en")) return "English";
    if (eql(l, "tr")) return "Turkish";
    return l;
}

fn validLang(l: []const u8) bool {
    if (l.len < 2 or l.len > 3) return false;
    for (l) |ch| if (!std.ascii.isLower(ch)) return false;
    return true;
}

/// Run one libtaijobi export and parse its JSON into `a`. Results live in
/// libtaijobi's scratch arena until the next reset, so copy, then reset.
fn call(a: Allocator, f: Export, input: []const u8) !?Value {
    const ptr = f(input.ptr, input.len) orelse {
        hanzi_reset_alloc();
        return null;
    };
    const len = std.mem.readInt(u32, ptr[0..4], .little);
    const bytes = try a.dupe(u8, ptr[4..][0..len]);
    hanzi_reset_alloc();
    return json.parseFromSliceLeaky(Value, a, bytes, .{}) catch error.BadJson;
}

// --- small helpers ---

fn nowMs(io: Io) i64 {
    return Io.Clock.now(.real, io).toMilliseconds();
}

/// Milliseconds since 1970 as `YYYY-MM-DD`, which reads better than a number.
fn writeDate(s: *json.Stringify, ms: i64) !void {
    if (ms <= 0) return s.write(null);
    const days = std.time.epoch.EpochDay{ .day = @intCast(@divFloor(ms, std.time.ms_per_day)) };
    const yd = days.calculateYearDay();
    const md = yd.calculateMonthDay();
    try s.print("\"{d:0>4}-{d:0>2}-{d:0>2}\"", .{ yd.year, md.month.numeric(), md.day_index + 1 });
}

fn wordArg(c: Ctx, args: ?ObjectMap, name: []const u8) !?[]const u8 {
    _ = c;
    const v = text.trim(argStr(args, name) orelse return null);
    if (v.len == 0 or v.len > MAX_INPUT) return null;
    if (!std.unicode.utf8ValidateSlice(v)) return null;
    return v;
}

fn argStr(args: ?ObjectMap, name: []const u8) ?[]const u8 {
    const v = (args orelse return null).get(name) orelse return null;
    return if (v == .string) v.string else null;
}

fn argInt(args: ?ObjectMap, name: []const u8) ?i64 {
    const v = (args orelse return null).get(name) orelse return null;
    return if (v == .integer) v.integer else null;
}

fn strField(v: Value, name: []const u8) ?[]const u8 {
    if (v != .object) return null;
    const f = v.object.get(name) orelse return null;
    return if (f == .string) f.string else null;
}

fn intField(v: Value, name: []const u8) i64 {
    if (v != .object) return 0;
    const f = v.object.get(name) orelse return 0;
    return if (f == .integer) f.integer else 0;
}

fn arrField(v: Value, name: []const u8) []Value {
    if (v != .object) return &.{};
    const f = v.object.get(name) orelse return &.{};
    return if (f == .array) f.array.items else &.{};
}

fn argError(c: Ctx, name: []const u8) !Outcome {
    return fail(c, try std.fmt.allocPrint(c.a, "Missing or empty argument: {s} (at most {d} bytes of UTF-8).", .{ name, MAX_INPUT }));
}

fn fail(_: Ctx, msg: []const u8) Outcome {
    return .{ .text = msg, .is_error = true };
}

fn eql(a: []const u8, b: []const u8) bool {
    return std.mem.eql(u8, a, b);
}

fn contains(hay: []const u8, needle: []const u8) bool {
    return std.mem.indexOf(u8, hay, needle) != null;
}

fn lessThan(_: void, a: []const u8, b: []const u8) bool {
    return std.mem.order(u8, a, b) == .lt;
}
