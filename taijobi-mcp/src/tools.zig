//! The six tools: lookup_word, split_sentence, search_words, get_word,
//! add_word, remove_word. Facts come from the dictionaries through
//! libtaijobi (the same exports the Android app calls); the word list is the
//! Eigenheim folder of word notes, words/<lang>/<Word>.md (notes.zig), read
//! and written through libtaijobi. A note is rewritten whole (temp file,
//! then rename); conflict copies are folded back into their note. An old
//! JSONL list is moved to notes once and kept in Apps/taijobi/archive.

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
extern fn hanzi_notes_read(ptr: [*]const u8, len: usize) ?[*]const u8;
extern fn hanzi_note_save(ptr: [*]const u8, len: usize) ?[*]const u8;
extern fn hanzi_note_path(ptr: [*]const u8, len: usize) ?[*]const u8;
extern fn hanzi_notes_migrate(ptr: [*]const u8, len: usize) ?[*]const u8;

/// The `device` field of notes written here.
const DEVICE_NAME = "Mac";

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
        const w = try findWord(c, words, id) orelse continue;
        try s.beginObject();
        try s.objectField("id");
        try s.write(id);
        try s.objectField("word");
        try s.write(strField(w, "title") orelse word);
        try s.objectField("found_in");
        try s.write(arrField(w, "found").len);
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
        if (lang) |l| if (!eql(shortLang(w), l)) continue;
        if (query.len > 0 and !try matches(c.a, w, query)) continue;
        total += 1;
        if (total > limit) continue;
        const places = arrField(w, "found");
        try s.beginObject();
        try s.objectField("word");
        try s.write(strField(w, "title") orelse "");
        try s.objectField("lang");
        try s.write(shortLang(w));
        try s.objectField("found_in");
        try s.write(places.len);
        try s.objectField("changed");
        try writeDate(&s, intField(w, "changed_ms"));
        if (places.len > 0) {
            // The newest place.
            const last = places[places.len - 1];
            try s.objectField("sentence");
            try s.write(strField(last, "sentence") orelse "");
            if (strField(last, "source")) |src| if (src.len > 0) {
                try s.objectField("source");
                try s.write(src);
            };
        }
        try s.endObject();
    }
    try s.endArray();
    try s.objectField("total");
    try s.write(total);
    if (words.skipped.len > 0) {
        try s.objectField("unreadable_notes");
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
        const lang = shortLang(w);
        const title = strField(w, "title") orelse word;
        try s.beginObject();
        try s.objectField("word");
        try s.write(title);
        // The note's own fields, as a person sees them in Obsidian. reading
        // and meaning there are a copy; the dictionary entry below is the fact.
        for ([_][]const u8{ "lang", "path", "added", "changed", "device", "number", "put_away", "tags" }) |k| {
            const v = w.object.get(k) orelse continue;
            try s.objectField(k);
            try s.write(v);
        }
        try s.objectField("sightings");
        try s.beginArray();
        for (arrField(w, "found")) |place| {
            try s.beginObject();
            try s.objectField("sentence");
            try s.write(strField(place, "sentence") orelse "");
            if (strField(place, "source")) |src| if (src.len > 0) {
                try s.objectField("source");
                try s.write(src);
            };
            try s.objectField("saved");
            try writeDate(&s, intField(place, "added_ms"));
            try s.endObject();
        }
        try s.endArray();
        if (try call(c.a, &hanzi_search, title)) |found| {
            const p = try pick(c.a, lang, arrField(found, lang), try text.lower(c.a, title));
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
    const existing = try findWord(c, words, id);
    if (existing != null and sentence.len == 0) {
        return .{ .text = try std.fmt.allocPrint(c.a, "{{\"id\":\"{s}\",\"new\":false,\"note\":\"Already saved; pass a sentence to add where it was found.\"}}", .{id}) };
    }

    // An existing word keeps its note and the spelling it was saved with.
    const tag = if (eql(lang, "zh")) "zh-Hans" else lang;
    const path = if (existing) |e| strField(e, "path").? else try newPath(c, tag, word);
    const facts = try factsOf(c, word, lang);
    var number: i64 = 0;
    for (words.list) |w| number = @max(number, intField(w, "number"));

    var req: Io.Writer.Allocating = .init(c.a);
    var s: json.Stringify = .{ .writer = &req.writer };
    try s.beginObject();
    try s.objectField("text");
    try s.write(try readNote(c, path));
    try s.objectField("note");
    try s.beginObject();
    try s.objectField("title");
    try s.write(if (existing) |e| strField(e, "title") orelse word else word);
    try s.objectField("lang");
    try s.write(tag);
    try s.objectField("now");
    try s.write(try isoNow(c));
    try s.objectField("device");
    try s.write(DEVICE_NAME);
    try s.objectField("reading");
    try s.write(facts.reading);
    try s.objectField("meaning");
    try s.write(facts.meaning);
    try s.objectField("number");
    try s.write(number + 1);
    if (sentence.len > 0) {
        try s.objectField("found");
        try s.beginArray();
        try s.beginObject();
        try s.objectField("sentence");
        try s.write(sentence);
        if (try text.findAt(c.a, sentence, word)) |at| {
            try s.objectField("at");
            try s.write(at);
        }
        if (src) |o| {
            try s.objectField("source");
            try s.write(try sourceText(c.a, o));
        }
        try s.endObject();
        try s.endArray();
    }
    try s.endObject();
    try s.endObject();
    const note = (try callText(c.a, &hanzi_note_save, req.written())) orelse return fail(c, "The note could not be written.");
    try writeNote(c, path, note);

    var out: Io.Writer.Allocating = .init(c.a);
    var o: json.Stringify = .{ .writer = &out.writer };
    try o.beginObject();
    try o.objectField("id");
    try o.write(id);
    try o.objectField("new");
    try o.write(existing == null);
    try o.objectField("note");
    try o.write(path);
    try o.objectField("found_in");
    try o.write((if (existing) |e| arrField(e, "found").len else 0) + @intFromBool(sentence.len > 0));
    try o.endObject();
    return .{ .text = out.written() };
}

fn removeWord(c: Ctx, args: ?ObjectMap) !Outcome {
    const word = try wordArg(c, args, "word") orelse return argError(c, "word");
    const words = try loadWords(c);
    const hits = try saved(c, words, word, argStr(args, "lang"));
    if (hits.len == 0) return fail(c, try std.fmt.allocPrint(c.a, "\"{s}\" is not in the word list.", .{word}));
    if (hits.len > 1) return fail(c, try std.fmt.allocPrint(c.a, "\"{s}\" is saved in more than one language; pass lang.", .{word}));
    const path = strField(hits[0], "path") orelse return fail(c, "The saved word has no note.");
    var dir = try Io.Dir.openDirAbsolute(c.io, c.words_dir, .{});
    defer dir.close(c.io);
    dir.deleteFile(c.io, path) catch |err| switch (err) {
        error.FileNotFound => {},
        else => return err,
    };
    const id = try idOf(c, hits[0]);
    return .{ .text = try std.fmt.allocPrint(c.a, "{{\"removed\":\"{s}\",\"note\":\"{s}\"}}", .{ id, path }) };
}

// --- the word list ---

const Words = struct {
    /// Notes from hanzi_notes_read, newest change first.
    list: []const Value = &.{},
    /// Notes that couldn't be read, relative to words/.
    skipped: []const Value = &.{},
};

/// Read every note. Read on every call: Eigenheim changes notes underneath
/// us. Conflict copies are folded in (written back, copies deleted), and an
/// old JSONL list is moved to notes first.
fn loadWords(c: Ctx) !Words {
    try migrate(c);
    var dir = Io.Dir.openDirAbsolute(c.io, c.words_dir, .{ .iterate = true }) catch |err| switch (err) {
        error.FileNotFound => return .{},
        else => return err,
    };
    defer dir.close(c.io);
    const paths = try notePaths(c, dir);
    var frame: std.ArrayList(u8) = .empty;
    for (paths) |p| {
        const data = try dir.readFileAlloc(c.io, p, c.a, .limited(16 << 20));
        try chunk(c.a, &frame, p);
        try chunk(c.a, &frame, data);
    }
    const r = (try call(c.a, &hanzi_notes_read, frame.items)) orelse return error.ReadFailed;
    for (arrField(r, "writes")) |w| try writeNote(c, strField(w, "path").?, strField(w, "text").?);
    for (arrField(r, "deletes")) |d| if (d == .string) dir.deleteFile(c.io, d.string) catch {};
    return .{ .list = arrField(r, "notes"), .skipped = arrField(r, "skipped") };
}

/// `<lang>/<name>.md` under words/, sorted; hidden files (temp writes) left out.
fn notePaths(c: Ctx, dir: Io.Dir) ![]const []const u8 {
    var out: std.ArrayList([]const u8) = .empty;
    var it = dir.iterate();
    while (try it.next(c.io)) |e| {
        if (e.kind != .directory or e.name[0] == '.') continue;
        var sub = dir.openDir(c.io, e.name, .{ .iterate = true }) catch continue;
        defer sub.close(c.io);
        var sit = sub.iterate();
        while (try sit.next(c.io)) |f| {
            if ((f.kind != .file and f.kind != .sym_link) or f.name[0] == '.' or !std.mem.endsWith(u8, f.name, ".md")) continue;
            try out.append(c.a, try std.fs.path.join(c.a, &.{ e.name, f.name }));
        }
    }
    std.mem.sort([]const u8, out.items, {}, lessThan);
    return out.items;
}

/// The JSONL list (words/*.jsonl) becomes notes once: each word saved into
/// its note, then checked; only when every note has all its places are the
/// JSONL files moved to Apps/taijobi/archive.
fn migrate(c: Ctx) !void {
    var dir = Io.Dir.openDirAbsolute(c.io, c.words_dir, .{ .iterate = true }) catch return;
    defer dir.close(c.io);
    var names: std.ArrayList([]const u8) = .empty;
    var it = dir.iterate();
    while (try it.next(c.io)) |e| {
        if ((e.kind != .file and e.kind != .sym_link) or !std.mem.endsWith(u8, e.name, ".jsonl")) continue;
        try names.append(c.a, try c.a.dupe(u8, e.name));
    }
    if (names.items.len == 0) return;
    std.mem.sort([]const u8, names.items, {}, lessThan);
    var frame: std.ArrayList(u8) = .empty;
    for (names.items) |n| {
        try chunk(c.a, &frame, n);
        try chunk(c.a, &frame, try dir.readFileAlloc(c.io, n, c.a, .limited(256 << 20)));
    }
    const mig = (try call(c.a, &hanzi_notes_migrate, frame.items)) orelse return error.MigrateFailed;
    const planned = arrField(mig, "notes");
    for (planned) |p| {
        const path = strField(p, "path").?;
        var note = p.object.get("note").?.object;
        const lang = strField(.{ .object = note }, "lang") orelse "";
        const facts = try factsOf(c, strField(.{ .object = note }, "title") orelse "", lang[0 .. std.mem.indexOfScalar(u8, lang, '-') orelse lang.len]);
        try note.put(c.a, "reading", .{ .string = facts.reading });
        try note.put(c.a, "meaning", .{ .string = facts.meaning });
        var req: Io.Writer.Allocating = .init(c.a);
        var s: json.Stringify = .{ .writer = &req.writer };
        try s.beginObject();
        try s.objectField("text");
        try s.write(try readNote(c, path));
        try s.objectField("note");
        try s.write(Value{ .object = note });
        try s.endObject();
        const text_ = (try callText(c.a, &hanzi_note_save, req.written())) orelse continue;
        try writeNote(c, path, text_);
    }
    // Check before moving anything away.
    const paths = try notePaths(c, dir);
    var check: std.ArrayList(u8) = .empty;
    for (paths) |p| {
        try chunk(c.a, &check, p);
        try chunk(c.a, &check, try dir.readFileAlloc(c.io, p, c.a, .limited(16 << 20)));
    }
    const read = (try call(c.a, &hanzi_notes_read, check.items)) orelse return;
    for (planned) |p| {
        const want = arrField(p.object.get("note").?, "found").len;
        var ok = false;
        for (arrField(read, "notes")) |n| {
            if (eql(strField(n, "path") orelse "", strField(p, "path").?) and arrField(n, "found").len >= want) ok = true;
        }
        if (!ok) {
            log.warn("move to notes: {s} is missing places; the JSONL files stay", .{strField(p, "path").?});
            return;
        }
    }
    const archive = try std.fs.path.join(c.a, &.{ std.fs.path.dirname(c.words_dir) orelse c.words_dir, "archive" });
    try Io.Dir.cwd().createDirPath(c.io, archive);
    var adir = try Io.Dir.openDirAbsolute(c.io, archive, .{});
    defer adir.close(c.io);
    for (names.items) |n| {
        // A name already archived (a later file from the same device) gets " 2", " 3", …
        var to = n;
        var k: usize = 2;
        while (true) : (k += 1) {
            adir.access(c.io, to, .{}) catch break;
            to = try std.fmt.allocPrint(c.a, "{s} {d}.jsonl", .{ n[0 .. n.len - ".jsonl".len], k });
        }
        try Io.Dir.rename(dir, n, adir, to, c.io);
    }
    log.info("moved {d} words and {d} places from the JSONL list to notes", .{ intField(mig, "words"), intField(mig, "places") });
}

const log = std.log.scoped(.words);

fn chunk(a: Allocator, out: *std.ArrayList(u8), b: []const u8) !void {
    var len: [4]u8 = undefined;
    std.mem.writeInt(u32, &len, @intCast(b.len), .little);
    try out.appendSlice(a, &len);
    try out.appendSlice(a, b);
}

/// "de" for "de", "zh" for "zh-Hans".
fn shortLang(w: Value) []const u8 {
    const l = strField(w, "lang") orelse return "";
    return l[0 .. std.mem.indexOfScalar(u8, l, '-') orelse l.len];
}

/// "lang:word", the same id the app computes.
fn idOf(c: Ctx, w: Value) ![]const u8 {
    return text.wordId(c.a, shortLang(w), strField(w, "title") orelse "");
}

fn findWord(c: Ctx, words: Words, id: []const u8) !?Value {
    for (words.list) |w| if (eql(try idOf(c, w), id)) return w;
    return null;
}

/// Saved words spelled `word`, in `lang` or in any language.
fn saved(c: Ctx, words: Words, word: []const u8, lang: ?[]const u8) ![]const Value {
    var out: std.ArrayList(Value) = .empty;
    for (words.list) |w| {
        const l = shortLang(w);
        if (lang) |want| if (!eql(l, want)) continue;
        if (eql(try idOf(c, w), try text.wordId(c.a, l, word))) try out.append(c.a, w);
    }
    return out.items;
}

fn matches(a: Allocator, w: Value, query: []const u8) !bool {
    if (contains(try text.lower(a, strField(w, "title") orelse ""), query)) return true;
    for (arrField(w, "found")) |place| {
        if (contains(try text.lower(a, strField(place, "sentence") orelse ""), query)) return true;
        if (contains(try text.lower(a, strField(place, "source") orelse ""), query)) return true;
    }
    return false;
}

/// A source as a note writes it: a file as an Obsidian link, a page as its
/// URL, an app by name (same as notes.zig `sourceText` and the app).
fn sourceText(a: Allocator, o: ObjectMap) ![]const u8 {
    const v: Value = .{ .object = o };
    const name = strField(v, "name") orelse "";
    const url = strField(v, "url");
    const page = if (o.get("page")) |p| (if (p == .integer and p.integer > 0) p.integer else null) else null;
    const kind = strField(v, "kind") orelse if (url != null) "web" else "file";
    if (eql(kind, "file")) {
        if (page) |p| return std.fmt.allocPrint(a, "[[{s}#page={d}]]", .{ name, p });
        return std.fmt.allocPrint(a, "[[{s}]]", .{name});
    }
    return url orelse name;
}

/// A path for a new word; a different word already there gets " 2", " 3", …
fn newPath(c: Ctx, lang: []const u8, word: []const u8) ![]const u8 {
    var dir = Io.Dir.openDirAbsolute(c.io, c.words_dir, .{}) catch null;
    defer if (dir) |*d| d.close(c.io);
    var n: usize = 1;
    while (true) : (n += 1) {
        const title = if (n == 1) word else try std.fmt.allocPrint(c.a, "{s} {d}", .{ word, n });
        var req: Io.Writer.Allocating = .init(c.a);
        var s: json.Stringify = .{ .writer = &req.writer };
        try s.write(.{ .lang = lang, .title = title });
        const p = (try callText(c.a, &hanzi_note_path, req.written())) orelse return error.BadPath;
        const d = dir orelse return p;
        d.access(c.io, p, .{}) catch return p;
    }
}

/// The note's text, or null when there is none yet.
fn readNote(c: Ctx, path: []const u8) !?[]const u8 {
    var dir = Io.Dir.openDirAbsolute(c.io, c.words_dir, .{}) catch return null;
    defer dir.close(c.io);
    return dir.readFileAlloc(c.io, path, c.a, .limited(16 << 20)) catch |err| switch (err) {
        error.FileNotFound => null,
        else => err,
    };
}

/// Whole-file write: a hidden temp file beside it, then rename, so a sync
/// never sees half a note. An unchanged note isn't touched.
fn writeNote(c: Ctx, path: []const u8, data: []const u8) !void {
    if (try readNote(c, path)) |old| if (eql(old, data)) return;
    try Io.Dir.cwd().createDirPath(c.io, c.words_dir);
    var dir = try Io.Dir.openDirAbsolute(c.io, c.words_dir, .{});
    defer dir.close(c.io);
    if (std.fs.path.dirname(path)) |sub| try dir.createDirPath(c.io, sub);
    const base = std.fs.path.basename(path);
    const tmp = if (std.fs.path.dirname(path)) |sub|
        try std.fmt.allocPrint(c.a, "{s}/.{s}.tmp", .{ sub, base })
    else
        try std.fmt.allocPrint(c.a, ".{s}.tmp", .{base});
    try dir.writeFile(c.io, .{ .sub_path = tmp, .data = data });
    try Io.Dir.rename(dir, tmp, dir, path, c.io);
}

const Facts = struct { reading: []const u8 = "", meaning: []const u8 = "" };

/// Reading and first meaning from the dictionaries, for the note's copy.
fn factsOf(c: Ctx, word: []const u8, lang: []const u8) !Facts {
    const found = (try call(c.a, &hanzi_search, word)) orelse return .{};
    const p = try pick(c.a, lang, arrField(found, lang), try text.lower(c.a, word));
    if (!p.exact or p.items.len == 0) return .{};
    const e = p.items[0];
    if (eql(lang, "zh")) {
        const english = strField(e, "english") orelse "";
        return .{ .reading = strField(e, "pinyin") orelse "", .meaning = english[0 .. std.mem.indexOf(u8, english, "; ") orelse english.len] };
    }
    const groups = arrField(e, "groups");
    if (groups.len == 0) return .{};
    const senses = arrField(groups[0], "senses");
    return .{
        .reading = strField(groups[0], "ipa") orelse "",
        .meaning = if (senses.len > 0) strField(senses[0], "gloss") orelse "" else "",
    };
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

/// Like `call`, for exports that return text (a note), not JSON.
fn callText(a: Allocator, f: Export, input: []const u8) !?[]const u8 {
    const ptr = f(input.ptr, input.len) orelse {
        hanzi_reset_alloc();
        return null;
    };
    const len = std.mem.readInt(u32, ptr[0..4], .little);
    const bytes = try a.dupe(u8, ptr[4..][0..len]);
    hanzi_reset_alloc();
    return bytes;
}

// --- small helpers ---

/// Now as ISO 8601 in UTC: "2026-12-09T10:20:00Z".
fn isoNow(c: Ctx) ![]const u8 {
    const ms = nowMs(c.io);
    const secs: u64 = @intCast(@divFloor(ms, 1000));
    const es = std.time.epoch.EpochSeconds{ .secs = secs };
    const yd = es.getEpochDay().calculateYearDay();
    const md = yd.calculateMonthDay();
    const ds = es.getDaySeconds();
    return std.fmt.allocPrint(c.a, "{d:0>4}-{d:0>2}-{d:0>2}T{d:0>2}:{d:0>2}:{d:0>2}Z", .{
        yd.year, md.month.numeric(), md.day_index + 1, ds.getHoursIntoDay(), ds.getMinutesIntoHour(), ds.getSecondsIntoMinute(),
    });
}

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
