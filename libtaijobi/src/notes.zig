// The word list as notes: one Markdown file with YAML front matter per word,
// Eigenheim/Taijobi/words/<lang>/<Word>.md, readable in Obsidian
// (Eigenheim's docs/folder-conventions.md). Replaces the JSONL list of
// wordlist.zig (2026-12-09).
//
// The front matter is the data. The body is written once, then gets one quote
// per new place the word is found; what the user writes there is kept.
//
//   ---
//   title: Herz
//   lang: de
//   reading: /hɛrts/
//   meaning: heart
//   sentence: "Er hörte sein Herz in der stillen Wohnung laut schlagen."
//   source: "[[Der Steppenwolf.pdf#page=34]]"
//   added: 2026-12-09T11:20:00+01:00
//   changed: 2026-12-09T11:20:00+01:00
//   device: Poco
//   number: 35
//   tags: [idiom]
//   found:
//     - added: 2026-12-09T11:20:00+01:00
//       sentence: "Er hörte sein Herz in der stillen Wohnung laut schlagen."
//       at: [14, 4]
//       source: "[[Der Steppenwolf.pdf#page=34]]"
//       device: Poco
//   ---
//
// reading and meaning are a copy from the dictionaries for Obsidian; the apps
// never read them back (facts come from the dictionaries). sentence and source
// at the top repeat the first place, for Bases cards. A note someone writes by
// hand with only sentence/source gets them as its one place.
//
// Only the YAML that taijobi and Obsidian's property editor write is read:
// `key: scalar`, flow lists `[a, b]`, block lists of scalars or of flat maps,
// and `|`/`>` block scalars. Unknown keys are kept as written.

const std = @import("std");
const json = std.json;
const Allocator = std.mem.Allocator;
const Writer = std.Io.Writer;
const wordlist = @import("wordlist.zig");

pub const Found = struct {
    added: []const u8 = "",
    sentence: []const u8 = "",
    /// Code point offset and length of the word in the sentence.
    at: ?[2]i64 = null,
    /// A URL, an Obsidian link ("[[book.pdf#page=3]]") or an app's name.
    source: []const u8 = "",
    /// Where the file was on the device that saved it, to check it's still there.
    path: []const u8 = "",
    device: []const u8 = "",
};

pub const Note = struct {
    title: []const u8 = "",
    lang: []const u8 = "",
    reading: []const u8 = "",
    meaning: []const u8 = "",
    added: []const u8 = "",
    changed: []const u8 = "",
    device: []const u8 = "",
    number: i64 = 0,
    put_away: bool = false,
    tags: []const []const u8 = &.{},
    found: []const Found = &.{},
    /// Front matter entries with keys taijobi doesn't know, as written.
    extra: []const u8 = "",
    /// Everything after the front matter.
    body: []const u8 = "",
};

// --- Dates: ISO 8601 with offset ---

/// Milliseconds since 1970 for "2026-12-09T11:20:00+01:00" (fraction, "Z"
/// and a date alone are accepted); null when it isn't such a date.
pub fn isoToMs(s: []const u8) ?i64 {
    if (s.len < 10 or s[4] != '-' or s[7] != '-') return null;
    const y = std.fmt.parseInt(i64, s[0..4], 10) catch return null;
    const mo = std.fmt.parseInt(i64, s[5..7], 10) catch return null;
    const d = std.fmt.parseInt(i64, s[8..10], 10) catch return null;
    if (mo < 1 or mo > 12 or d < 1 or d > 31) return null;
    var ms = daysFromCivil(y, mo, d) * 86_400_000;
    if (s.len == 10) return ms;
    if (s.len < 19 or (s[10] != 'T' and s[10] != ' ') or s[13] != ':' or s[16] != ':') return null;
    const h = std.fmt.parseInt(i64, s[11..13], 10) catch return null;
    const mi = std.fmt.parseInt(i64, s[14..16], 10) catch return null;
    const se = std.fmt.parseInt(i64, s[17..19], 10) catch return null;
    ms += ((h * 60 + mi) * 60 + se) * 1000;
    var i: usize = 19;
    if (i < s.len and s[i] == '.') {
        i += 1;
        var frac: i64 = 0;
        var digits: usize = 0;
        while (i < s.len and std.ascii.isDigit(s[i])) : (i += 1) {
            if (digits < 3) frac = frac * 10 + (s[i] - '0');
            digits += 1;
        }
        while (digits < 3) : (digits += 1) frac *= 10;
        ms += frac;
    }
    if (i == s.len) return ms; // no offset: taken as UTC
    if (s[i] == 'Z' and i + 1 == s.len) return ms;
    if ((s[i] == '+' or s[i] == '-') and s.len == i + 6 and s[i + 3] == ':') {
        const oh = std.fmt.parseInt(i64, s[i + 1 .. i + 3], 10) catch return null;
        const om = std.fmt.parseInt(i64, s[i + 4 .. i + 6], 10) catch return null;
        const off = (oh * 60 + om) * 60_000;
        return if (s[i] == '+') ms - off else ms + off;
    }
    return null;
}

/// "2026-12-09T11:20:00+01:00" for [ms] at [offset_min] east of UTC ("Z" for 0).
pub fn formatIso(buf: *[32]u8, ms: i64, offset_min: i64) []const u8 {
    const local = @divFloor(ms, 1000) + offset_min * 60;
    const days = @divFloor(local, 86_400);
    const secs = local - days * 86_400;
    const c = civilFromDays(days);
    const h: u64 = @intCast(@divFloor(secs, 3600));
    const mi: u64 = @intCast(@divFloor(@mod(secs, 3600), 60));
    const se: u64 = @intCast(@mod(secs, 60));
    const y: u64 = @intCast(c.y);
    const head = std.fmt.bufPrint(buf, "{d:0>4}-{d:0>2}-{d:0>2}T{d:0>2}:{d:0>2}:{d:0>2}", .{ y, c.m, c.d, h, mi, se }) catch unreachable;
    if (offset_min == 0) {
        buf[head.len] = 'Z';
        return buf[0 .. head.len + 1];
    }
    const sign: u8 = if (offset_min > 0) '+' else '-';
    const a: u64 = @intCast(@abs(offset_min));
    const tail = std.fmt.bufPrint(buf[head.len..], "{c}{d:0>2}:{d:0>2}", .{ sign, a / 60, a % 60 }) catch unreachable;
    return buf[0 .. head.len + tail.len];
}

// Howard Hinnant's civil-date algorithms.
fn daysFromCivil(y0: i64, m: i64, d: i64) i64 {
    const y = if (m <= 2) y0 - 1 else y0;
    const era = @divFloor(y, 400);
    const yoe = y - era * 400;
    const mp = @mod(m + 9, 12);
    const doy = @divFloor(153 * mp + 2, 5) + d - 1;
    const doe = yoe * 365 + @divFloor(yoe, 4) - @divFloor(yoe, 100) + doy;
    return era * 146_097 + doe - 719_468;
}

fn civilFromDays(z0: i64) struct { y: i64, m: u64, d: u64 } {
    const z = z0 + 719_468;
    const era = @divFloor(z, 146_097);
    const doe = z - era * 146_097;
    const yoe = @divFloor(doe - @divFloor(doe, 1460) + @divFloor(doe, 36_524) - @divFloor(doe, 146_096), 365);
    const doy = doe - (365 * yoe + @divFloor(yoe, 4) - @divFloor(yoe, 100));
    const mp = @divFloor(5 * doy + 2, 153);
    const d = doy - @divFloor(153 * mp + 2, 5) + 1;
    const m = if (mp < 10) mp + 3 else mp - 9;
    return .{ .y = yoe + era * 400 + @as(i64, if (m <= 2) 1 else 0), .m = @intCast(m), .d = @intCast(d) };
}

fn msOf(s: []const u8) i64 {
    return isoToMs(s) orelse 0;
}

// --- File names ---

/// Longest file name, in bytes, ".md" included (folder conventions).
pub const max_name = 120;

/// `<lang>/<title>.md`: the language's first subtag as the folder ("zh" for
/// "zh-Hans"), the title as the name. Characters a file name or an Obsidian
/// link can't hold become "_", and the name is cut to 120 bytes on a
/// character boundary. The caller passes the title in NFC.
pub fn notePath(a: Allocator, lang: []const u8, title: []const u8) Allocator.Error![]const u8 {
    var name: std.ArrayList(u8) = .empty;
    for (title, 0..) |c, i| {
        const bad = c < 0x20 or c == 0x7f or std.mem.indexOfScalar(u8, "/\\:*?\"<>|#^[]", c) != null or
            (i == 0 and c == '.');
        try name.append(a, if (bad) '_' else c);
    }
    var n: []const u8 = name.items;
    while (n.len > 0 and (n[n.len - 1] == ' ' or n[n.len - 1] == '.')) n.len -= 1;
    while (n.len > 0 and n[0] == ' ') n = n[1..];
    if (n.len > max_name - 3) {
        var cut: usize = max_name - 3;
        while (cut > 0 and (n[cut] & 0xC0) == 0x80) cut -= 1;
        n = n[0..cut];
    }
    if (n.len == 0) n = "_";
    const folder = lang[0 .. std.mem.indexOfScalar(u8, lang, '-') orelse lang.len];
    return std.fmt.allocPrint(a, "{s}/{s}.md", .{ if (folder.len == 0) "und" else folder, n });
}

/// "de/Herz.md" for "de/Herz (conflict from Poco, 2026-12-09).md" and
/// "… (conflict from Mac, 2026-12-09) (2).md"; null for a name that isn't a
/// conflict copy.
pub fn conflictOriginal(a: Allocator, path: []const u8) Allocator.Error!?[]const u8 {
    if (!std.mem.endsWith(u8, path, ".md")) return null;
    var stem = path[0 .. path.len - 3];
    // An optional " (N)" after the copy's name.
    if (stem.len > 4 and stem[stem.len - 1] == ')') {
        const open = std.mem.lastIndexOfScalar(u8, stem, '(') orelse return null;
        const inner = stem[open + 1 .. stem.len - 1];
        if (open > 0 and stem[open - 1] == ' ' and inner.len > 0 and allDigits(inner)) stem = stem[0 .. open - 1];
    }
    const mark = " (conflict from ";
    const at = std.mem.lastIndexOf(u8, stem, mark) orelse return null;
    if (stem[stem.len - 1] != ')') return null;
    return try std.fmt.allocPrint(a, "{s}.md", .{stem[0..at]});
}

fn allDigits(s: []const u8) bool {
    for (s) |c| if (!std.ascii.isDigit(c)) return false;
    return true;
}

// --- Reading the front matter ---

/// The note in [text]; null when it doesn't start with a front matter block.
pub fn parse(a: Allocator, text0: []const u8) Allocator.Error!?Note {
    var text = text0;
    if (std.mem.startsWith(u8, text, "\xEF\xBB\xBF")) text = text[3..];
    var lines: std.ArrayList([]const u8) = .empty;
    var rest = text;
    var body: []const u8 = "";
    var first = true;
    var closed = false;
    while (rest.len > 0) {
        const nl = std.mem.indexOfScalar(u8, rest, '\n');
        const raw = if (nl) |i| rest[0..i] else rest;
        rest = if (nl) |i| rest[i + 1 ..] else "";
        const line = std.mem.trimEnd(u8, raw, "\r");
        if (first) {
            if (!std.mem.eql(u8, std.mem.trimEnd(u8, line, " "), "---")) return null;
            first = false;
            continue;
        }
        const t = std.mem.trimEnd(u8, line, " ");
        if (std.mem.eql(u8, t, "---") or std.mem.eql(u8, t, "...")) {
            closed = true;
            body = rest;
            break;
        }
        try lines.append(a, line);
    }
    if (!closed) return null;

    var n = Note{ .body = body };
    var extra: std.ArrayList(u8) = .empty;
    var tags: std.ArrayList([]const u8) = .empty;
    var found: std.ArrayList(Found) = .empty;
    var top_sentence: []const u8 = "";
    var top_source: []const u8 = "";

    var i: usize = 0;
    while (i < lines.items.len) {
        const line = lines.items[i];
        const start = i;
        i += 1;
        if (line.len == 0 or line[0] == ' ' or line[0] == '#' or line[0] == '-') continue;
        const colon = std.mem.indexOfScalar(u8, line, ':') orelse continue;
        const key = std.mem.trim(u8, line[0..colon], " ");
        const val = std.mem.trim(u8, line[colon + 1 ..], " \t");
        // The entry's block: following lines that are indented, list items or blank.
        while (i < lines.items.len) : (i += 1) {
            const l = lines.items[i];
            if (l.len > 0 and l[0] != ' ' and l[0] != '-' and l[0] != '\t') break;
        }
        var end = i;
        while (end > start + 1 and std.mem.trim(u8, lines.items[end - 1], " \t").len == 0) end -= 1;
        const block = lines.items[start + 1 .. end];

        const Key = enum { title, lang, reading, meaning, added, changed, device, number, put_away, tags, found, sentence, source };
        const k = std.meta.stringToEnum(Key, key) orelse {
            for (lines.items[start..end]) |l| {
                try extra.appendSlice(a, l);
                try extra.append(a, '\n');
            }
            continue;
        };
        switch (k) {
            .tags => {
                if (val.len > 0) {
                    for (try flowList(a, val)) |t| if (t.len > 0) try tags.append(a, t);
                } else for (try blockItems(a, block)) |item| {
                    const t = try scalar(a, item.first);
                    if (t.len > 0) try tags.append(a, t);
                }
            },
            .found => if (val.len == 0) for (try blockItems(a, block)) |item| {
                if (try foundItem(a, item)) |f| try found.append(a, f);
            },
            else => {
                const s = try scalarOrBlock(a, val, block);
                switch (k) {
                    .title => n.title = s,
                    .lang => n.lang = s,
                    .reading => n.reading = s,
                    .meaning => n.meaning = s,
                    .added => n.added = s,
                    .changed => n.changed = s,
                    .device => n.device = s,
                    .number => n.number = std.fmt.parseInt(i64, s, 10) catch 0,
                    .put_away => n.put_away = std.mem.eql(u8, s, "true"),
                    .sentence => top_sentence = s,
                    .source => top_source = s,
                    .tags, .found => unreachable,
                }
            },
        }
    }
    if (found.items.len == 0 and (top_sentence.len > 0 or top_source.len > 0)) {
        try found.append(a, .{ .added = n.added, .sentence = top_sentence, .source = top_source, .device = n.device });
    }
    n.tags = tags.items;
    n.found = found.items;
    n.extra = extra.items;
    return n;
}

const Item = struct {
    /// The text after "- " on the item's first line.
    first: []const u8,
    /// The item's other lines, trimmed.
    more: []const []const u8,
};

fn blockItems(a: Allocator, block: []const []const u8) Allocator.Error![]Item {
    var items: std.ArrayList(Item) = .empty;
    var more: std.ArrayList([]const u8) = .empty;
    var first: ?[]const u8 = null;
    for (block) |l| {
        const t = std.mem.trimStart(u8, l, " \t");
        if (std.mem.startsWith(u8, t, "- ") or std.mem.eql(u8, t, "-")) {
            if (first) |f| try items.append(a, .{ .first = f, .more = try more.toOwnedSlice(a) });
            first = std.mem.trim(u8, t[1..], " \t");
        } else if (first != null and t.len > 0) {
            try more.append(a, std.mem.trimEnd(u8, t, " \t"));
        }
    }
    if (first) |f| try items.append(a, .{ .first = f, .more = try more.toOwnedSlice(a) });
    return items.items;
}

fn foundItem(a: Allocator, item: Item) Allocator.Error!?Found {
    var f = Found{};
    var any = false;
    const all = try a.alloc([]const u8, item.more.len + 1);
    all[0] = item.first;
    @memcpy(all[1..], item.more);
    for (all) |l| {
        const colon = std.mem.indexOfScalar(u8, l, ':') orelse continue;
        const key = std.mem.trim(u8, l[0..colon], " ");
        const val = std.mem.trim(u8, l[colon + 1 ..], " \t");
        if (std.mem.eql(u8, key, "at")) {
            const parts = try flowList(a, val);
            if (parts.len == 2) {
                const x = std.fmt.parseInt(i64, parts[0], 10) catch continue;
                const y = std.fmt.parseInt(i64, parts[1], 10) catch continue;
                f.at = .{ x, y };
            }
            continue;
        }
        const s = try scalar(a, val);
        if (std.mem.eql(u8, key, "added")) f.added = s //
        else if (std.mem.eql(u8, key, "sentence")) f.sentence = s //
        else if (std.mem.eql(u8, key, "source")) f.source = s //
        else if (std.mem.eql(u8, key, "path")) f.path = s //
        else if (std.mem.eql(u8, key, "device")) f.device = s //
        else continue;
        any = true;
    }
    return if (any) f else null;
}

fn scalarOrBlock(a: Allocator, val: []const u8, block: []const []const u8) Allocator.Error![]const u8 {
    if (val.len == 0 or (val[0] != '|' and val[0] != '>')) return scalar(a, val);
    var out: std.ArrayList(u8) = .empty;
    for (block, 0..) |l, i| {
        if (i > 0) try out.append(a, if (val[0] == '|') '\n' else ' ');
        try out.appendSlice(a, std.mem.trim(u8, l, " \t"));
    }
    return out.items;
}

/// One YAML scalar: "double quoted", 'single quoted' or plain.
fn scalar(a: Allocator, raw0: []const u8) Allocator.Error![]const u8 {
    const raw = std.mem.trim(u8, raw0, " \t");
    if (raw.len == 0) return "";
    if (raw[0] == '"') {
        var out: std.ArrayList(u8) = .empty;
        var i: usize = 1;
        while (i < raw.len and raw[i] != '"') : (i += 1) {
            if (raw[i] != '\\' or i + 1 >= raw.len) {
                try out.append(a, raw[i]);
                continue;
            }
            i += 1;
            switch (raw[i]) {
                'n' => try out.append(a, '\n'),
                't' => try out.append(a, '\t'),
                'r' => try out.append(a, '\r'),
                '0' => try out.append(a, 0),
                'u' => if (i + 4 < raw.len) {
                    const cp = std.fmt.parseInt(u21, raw[i + 1 .. i + 5], 16) catch 0xFFFD;
                    var buf: [4]u8 = undefined;
                    const len = std.unicode.utf8Encode(cp, &buf) catch 0;
                    try out.appendSlice(a, buf[0..len]);
                    i += 4;
                },
                else => try out.append(a, raw[i]),
            }
        }
        return out.items;
    }
    if (raw[0] == '\'') {
        const end = if (raw.len > 1 and raw[raw.len - 1] == '\'') raw.len - 1 else raw.len;
        return std.mem.replaceOwned(u8, a, raw[1..end], "''", "'");
    }
    var s = raw;
    if (std.mem.indexOf(u8, s, " #")) |c| s = std.mem.trimEnd(u8, s[0..c], " \t");
    if (std.mem.eql(u8, s, "~") or std.mem.eql(u8, s, "null")) return "";
    return s;
}

/// `[a, "b, c", 'd']` → its items.
fn flowList(a: Allocator, raw0: []const u8) Allocator.Error![]const []const u8 {
    var raw = std.mem.trim(u8, raw0, " \t");
    if (raw.len < 2 or raw[0] != '[' or raw[raw.len - 1] != ']') {
        const one = try scalar(a, raw);
        if (one.len == 0) return &.{};
        const out = try a.alloc([]const u8, 1);
        out[0] = one;
        return out;
    }
    raw = raw[1 .. raw.len - 1];
    var out: std.ArrayList([]const u8) = .empty;
    var start: usize = 0;
    var q: u8 = 0;
    var i: usize = 0;
    while (i <= raw.len) : (i += 1) {
        const c: u8 = if (i < raw.len) raw[i] else ',';
        if (q != 0) {
            if (c == '\\' and q == '"') i += 1 else if (c == q) q = 0;
        } else if (c == '"' or c == '\'') {
            q = c;
        } else if (c == ',') {
            const item = std.mem.trim(u8, raw[start..@min(i, raw.len)], " \t");
            if (item.len > 0) try out.append(a, try scalar(a, item));
            start = i + 1;
        }
    }
    return out.items;
}

// --- Writing ---

/// Plain if YAML reads it back unchanged; double-quoted (JSON escapes, which
/// YAML accepts) otherwise.
fn writeScalar(w: *Writer, s: []const u8) Writer.Error!void {
    if (plainOk(s)) return w.writeAll(s);
    try json.Stringify.encodeJsonString(s, .{}, w);
}

fn plainOk(s: []const u8) bool {
    if (s.len == 0) return false;
    if (std.mem.indexOfScalar(u8, "-?:,[]{}#&*!|>'\"%@` ", s[0]) != null) return false;
    if (s[s.len - 1] == ' ' or s[s.len - 1] == ':') return false;
    if (std.mem.indexOf(u8, s, ": ") != null or std.mem.indexOf(u8, s, " #") != null) return false;
    for (s) |c| if (c < 0x20 or c == '"' or c == '\\') return false;
    const words = [_][]const u8{ "true", "false", "yes", "no", "on", "off", "null", "~" };
    for (words) |x| if (std.ascii.eqlIgnoreCase(s, x)) return false;
    // Numbers and dates would come back as something else.
    if (std.ascii.isDigit(s[0]) or s[0] == '.' or s[0] == '+') return false;
    return true;
}

fn field(w: *Writer, indent: []const u8, key: []const u8, val: []const u8) Writer.Error!void {
    if (val.len == 0) return;
    try w.print("{s}{s}: ", .{ indent, key });
    try writeScalar(w, val);
    try w.writeByte('\n');
}

/// Dates are plain (ISO 8601 never needs quotes), so Obsidian shows them as dates.
fn dateField(w: *Writer, indent: []const u8, key: []const u8, val: []const u8) Writer.Error!void {
    if (val.len == 0) return;
    if (isoToMs(val) == null) return field(w, indent, key, val);
    try w.print("{s}{s}: {s}\n", .{ indent, key, val });
}

pub fn render(a: Allocator, n: Note) Allocator.Error![]const u8 {
    var out: Writer.Allocating = .init(a);
    writeNote(&out.writer, n) catch return error.OutOfMemory;
    return out.written();
}

fn writeNote(w: *Writer, n: Note) Writer.Error!void {
    try w.writeAll("---\n");
    try field(w, "", "title", n.title);
    try field(w, "", "lang", n.lang);
    try field(w, "", "reading", n.reading);
    try field(w, "", "meaning", n.meaning);
    if (n.found.len > 0) {
        try field(w, "", "sentence", n.found[0].sentence);
        try field(w, "", "source", n.found[0].source);
    }
    try dateField(w, "", "added", n.added);
    try dateField(w, "", "changed", n.changed);
    try field(w, "", "device", n.device);
    if (n.number > 0) try w.print("number: {d}\n", .{n.number});
    if (n.put_away) try w.writeAll("put_away: true\n");
    try w.writeAll("tags: [");
    for (n.tags, 0..) |t, i| {
        if (i > 0) try w.writeAll(", ");
        try writeScalar(w, t);
    }
    try w.writeAll("]\n");
    if (n.found.len > 0) {
        try w.writeAll("found:\n");
        for (n.found) |f| {
            try w.writeAll("  - ");
            // The first key goes on the "- " line.
            var indent: []const u8 = "";
            if (f.added.len > 0) {
                try dateField(w, indent, "added", f.added);
                indent = "    ";
            }
            if (f.sentence.len > 0) {
                try field(w, indent, "sentence", f.sentence);
                indent = "    ";
            }
            if (f.at) |at| {
                try w.print("{s}at: [{d}, {d}]\n", .{ indent, at[0], at[1] });
                indent = "    ";
            }
            if (f.source.len > 0) {
                try field(w, indent, "source", f.source);
                indent = "    ";
            }
            if (f.path.len > 0) {
                try field(w, indent, "path", f.path);
                indent = "    ";
            }
            if (f.device.len > 0) {
                try field(w, indent, "device", f.device);
                indent = "    ";
            }
            if (indent.len == 0) try w.writeAll("{}\n");
        }
    }
    try w.writeAll(n.extra);
    try w.writeAll("---\n");
    try w.writeAll(n.body);
}

/// "> Er hörte sein **Herz** in …\n> — [[book.pdf#page=34]] · 2026-12-09\n"
fn quote(a: Allocator, f: Found) Allocator.Error![]const u8 {
    if (f.sentence.len == 0) return "";
    var out: std.ArrayList(u8) = .empty;
    try out.appendSlice(a, "> ");
    const s = try oneLine(a, f.sentence);
    var bolded = false;
    if (f.at) |at| if (std.mem.indexOfScalar(u8, s, '*') == null and at[0] >= 0 and at[1] > 0) {
        if (byteOffset(s, @intCast(at[0]))) |lo| if (byteOffset(s, @intCast(at[0] + at[1]))) |hi| {
            try out.print(a, "{s}**{s}**{s}", .{ s[0..lo], s[lo..hi], s[hi..] });
            bolded = true;
        };
    };
    if (!bolded) try out.appendSlice(a, s);
    try out.append(a, '\n');
    const date = if (f.added.len >= 10) f.added[0..10] else "";
    if (f.source.len > 0 or date.len > 0) {
        try out.appendSlice(a, "> —");
        if (f.source.len > 0) try out.print(a, " {s}", .{f.source});
        if (f.source.len > 0 and date.len > 0) try out.appendSlice(a, " ·");
        if (date.len > 0) try out.print(a, " {s}", .{date});
        try out.append(a, '\n');
    }
    return out.items;
}

fn oneLine(a: Allocator, s: []const u8) Allocator.Error![]const u8 {
    const t = try a.dupe(u8, std.mem.trim(u8, s, " \t\r\n"));
    for (t) |*c| if (c.* == '\n' or c.* == '\r') {
        c.* = ' ';
    };
    return t;
}

/// Byte offset of code point [cp] in [s]; s.len for the end.
fn byteOffset(s: []const u8, cp: usize) ?usize {
    var i: usize = 0;
    var n: usize = 0;
    while (n < cp) : (n += 1) {
        if (i >= s.len) return null;
        i += std.unicode.utf8ByteSequenceLength(s[i]) catch return null;
    }
    return if (i <= s.len) i else null;
}

fn newBody(a: Allocator, n: Note) Allocator.Error![]const u8 {
    var out: std.ArrayList(u8) = .empty;
    try out.print(a, "\n# {s}\n", .{n.title});
    for (n.found) |f| {
        const q = try quote(a, f);
        if (q.len == 0) continue;
        try out.append(a, '\n');
        try out.appendSlice(a, q);
    }
    return out.items;
}

// --- Saving and editing ---

pub const Save = struct {
    title: []const u8,
    lang: []const u8,
    /// ISO 8601 with offset.
    now: []const u8,
    device: []const u8,
    reading: []const u8 = "",
    meaning: []const u8 = "",
    tags: []const []const u8 = &.{},
    /// New places. One already in the note (same sentence and source) isn't added again.
    found: []const Found = &.{},
    /// For a new note: its stub number. Ignored when the note exists.
    number: i64 = 0,
    /// Migration: keep these instead of `now`.
    added: []const u8 = "",
    changed: []const u8 = "",
};

/// The note after saving [s] into [existing] (null or unreadable: a new note).
pub fn save(a: Allocator, existing: ?[]const u8, s: Save) Allocator.Error![]const u8 {
    var n = (if (existing) |t| try parse(a, t) else null) orelse Note{
        .title = s.title,
        .lang = s.lang,
        .added = if (s.added.len > 0) s.added else s.now,
        .device = s.device,
        .number = s.number,
    };
    const is_new = n.body.len == 0 and n.found.len == 0 and existing == null;
    if (n.title.len == 0) n.title = s.title;
    if (n.lang.len == 0) n.lang = s.lang;
    if (n.added.len == 0) n.added = if (s.added.len > 0) s.added else s.now;
    if (s.reading.len > 0) n.reading = s.reading;
    if (s.meaning.len > 0) n.meaning = s.meaning;
    n.changed = if (s.changed.len > 0) s.changed else s.now;

    var tags: std.ArrayList([]const u8) = .empty;
    try tags.appendSlice(a, n.tags);
    for (s.tags) |t| if (!contains(tags.items, t)) try tags.append(a, t);
    n.tags = tags.items;

    var found: std.ArrayList(Found) = .empty;
    try found.appendSlice(a, n.found);
    var body: std.ArrayList(u8) = .empty;
    try body.appendSlice(a, n.body);
    for (s.found) |f0| {
        var f = f0;
        if (f.added.len == 0) f.added = s.now;
        if (f.device.len == 0) f.device = s.device;
        if (hasPlace(found.items, f)) continue;
        try found.append(a, f);
        if (!is_new) {
            const q = try quote(a, f);
            if (q.len > 0) {
                if (body.items.len > 0 and body.items[body.items.len - 1] != '\n') try body.append(a, '\n');
                try body.append(a, '\n');
                try body.appendSlice(a, q);
            }
        }
    }
    n.found = found.items;
    n.body = if (is_new or n.body.len == 0 and existing == null) try newBody(a, n) else body.items;
    return render(a, n);
}

fn contains(list: []const []const u8, s: []const u8) bool {
    for (list) |x| if (std.mem.eql(u8, x, s)) return true;
    return false;
}

fn hasPlace(list: []const Found, f: Found) bool {
    for (list) |x| {
        if (std.mem.eql(u8, x.sentence, f.sentence) and std.mem.eql(u8, x.source, f.source)) return true;
    }
    return false;
}

pub const Edit = struct {
    now: []const u8,
    put_away: ?bool = null,
    /// Remove the place with this `added`.
    remove_found: ?[]const u8 = null,
    /// The dictionary copy, filled in once a dictionary has the word. Not a
    /// change by the person, so `changed` stays.
    reading: ?[]const u8 = null,
    meaning: ?[]const u8 = null,
};

/// [text] after [e]; null when [text] isn't a note.
pub fn edit(a: Allocator, text: []const u8, e: Edit) Allocator.Error!?[]const u8 {
    var n = try parse(a, text) orelse return null;
    if (e.put_away) |p| n.put_away = p;
    if (e.remove_found) |id| {
        var kept: std.ArrayList(Found) = .empty;
        for (n.found) |f| if (!std.mem.eql(u8, f.added, id)) try kept.append(a, f);
        n.found = kept.items;
    }
    if (e.reading) |v| n.reading = v;
    if (e.meaning) |v| n.meaning = v;
    if (e.put_away != null or e.remove_found != null) n.changed = e.now;
    return try render(a, n);
}

// --- JSON in, for the C ABI ---

pub const SaveIn = struct { text: ?[]const u8 = null, note: Save };
pub const EditIn = struct { text: []const u8, edit: Edit };
pub const PathIn = struct { lang: []const u8, title: []const u8 };

pub fn fromJson(comptime T: type, a: Allocator, input: []const u8) ?T {
    return json.parseFromSliceLeaky(T, a, input, .{ .ignore_unknown_fields = true, .allocate = .alloc_always }) catch null;
}

// --- Moving the JSONL word list to notes ---

/// How a JSONL sighting's `src` is written as a note's `source`: a file as an
/// Obsidian link ("[[book.pdf#page=3]]"), a web page as its URL, an app by name.
/// The apps read it back the same way (WordList.kt `sourceOf`).
pub fn sourceText(a: Allocator, src: json.Value) Allocator.Error![]const u8 {
    if (src != .object) return "";
    const o = src.object;
    const str = struct {
        fn get(obj: json.ObjectMap, k: []const u8) []const u8 {
            const v = obj.get(k) orelse return "";
            return if (v == .string) v.string else "";
        }
    }.get;
    const kind = str(o, "kind");
    const name = str(o, "name");
    if (std.mem.eql(u8, kind, "file") and name.len > 0) {
        if (o.get("page")) |p| if (p == .integer) return std.fmt.allocPrint(a, "[[{s}#page={d}]]", .{ name, p.integer });
        return std.fmt.allocPrint(a, "[[{s}]]", .{name});
    }
    const url = str(o, "url");
    if (url.len > 0) return url;
    return name;
}

pub const Planned = struct { path: []const u8, note: Save };

pub const Migration = struct {
    notes: []const Planned,
    /// Words and places in the JSONL list (a place saved twice counted once),
    /// to compare with the notes after.
    words: usize,
    places: usize,
};

/// One Save per word that isn't deleted: its places in the order they were
/// found, numbered by when each word was first saved. Dates are written in
/// UTC ("Z"). reading and meaning are left for the caller to fill from the
/// dictionaries.
pub fn fromWordList(a: Allocator, m: *const wordlist.Merged) Allocator.Error!Migration {
    const W = struct { id: []const u8, rec: *const wordlist.Record, first: i64, found: std.ArrayList(Found) = .empty, firsts: std.ArrayList(i64) = .empty };
    var words: std.array_hash_map.String(W) = .empty;
    for (m.words.keys(), m.words.values()) |id, *rec| {
        if (rec.deleted()) continue;
        const w = rec.get("word") orelse continue;
        if (w != .string or w.string.len == 0) continue;
        try words.put(a, id, .{ .id = id, .rec = rec, .first = rec.first });
    }
    var places: usize = 0;
    for (m.sightings.values()) |*rec| {
        if (rec.deleted()) continue;
        const wid = rec.get("w") orelse continue;
        if (wid != .string) continue;
        const w = words.getPtr(wid.string) orelse continue;
        const sentence = rec.get("sentence") orelse continue;
        if (sentence != .string or sentence.string.len == 0) continue;
        var f = Found{ .sentence = sentence.string, .device = rec.first_device };
        if (rec.get("at")) |at| if (at == .array and at.array.items.len == 2 and at.array.items[0] == .integer and at.array.items[1] == .integer) {
            f.at = .{ at.array.items[0].integer, at.array.items[1].integer };
        };
        if (rec.get("src")) |src| {
            f.source = try sourceText(a, src);
            if (src == .object) if (src.object.get("path")) |p| if (p == .string) {
                f.path = p.string;
            };
        }
        // The same place saved twice (an exported copy of a list, say) is one place.
        if (hasPlace(w.found.items, f)) continue;
        var buf: [32]u8 = undefined;
        f.added = try a.dupe(u8, formatIso(&buf, rec.first, 0));
        try w.found.append(a, f);
        try w.firsts.append(a, rec.first);
        w.first = @min(w.first, rec.first);
        places += 1;
    }

    const list = words.values();
    std.mem.sort(W, list, {}, struct {
        fn lt(_: void, x: W, y: W) bool {
            if (x.first != y.first) return x.first < y.first;
            return std.mem.order(u8, x.id, y.id) == .lt;
        }
    }.lt);
    var out: std.ArrayList(Planned) = .empty;
    var taken: std.StringHashMapUnmanaged(void) = .empty;
    for (list, 1..) |*w, number| {
        // Places in the order they were found.
        const idx = try a.alloc(usize, w.found.items.len);
        for (idx, 0..) |*x, i| x.* = i;
        std.mem.sort(usize, idx, w.firsts.items, struct {
            fn lt(firsts: []const i64, x: usize, y: usize) bool {
                return firsts[x] < firsts[y];
            }
        }.lt);
        const found = try a.alloc(Found, idx.len);
        for (idx, 0..) |x, i| found[i] = w.found.items[x];

        const title = w.rec.get("word").?.string;
        const lang0 = if (w.rec.get("lang")) |l| (if (l == .string) l.string else "") else "";
        const short = if (lang0.len > 0) lang0 else w.id[0 .. std.mem.indexOfScalar(u8, w.id, ':') orelse 0];
        const lang = if (std.mem.eql(u8, short, "zh")) "zh-Hans" else short;
        var buf1: [32]u8 = undefined;
        var buf2: [32]u8 = undefined;
        var path = try notePath(a, lang, title);
        var n: usize = 2;
        while (taken.contains(path)) : (n += 1) {
            const stem = try std.fmt.allocPrint(a, "{s} {d}", .{ title, n });
            path = try notePath(a, lang, stem);
        }
        try taken.put(a, path, {});
        try out.append(a, .{ .path = path, .note = .{
            .title = title,
            .lang = lang,
            .now = try a.dupe(u8, formatIso(&buf2, w.rec.latest, 0)),
            .device = w.rec.first_device,
            .number = @intCast(number),
            .added = try a.dupe(u8, formatIso(&buf1, w.first, 0)),
            .changed = try a.dupe(u8, formatIso(&buf2, @max(w.rec.latest, lastOf(w.firsts.items)), 0)),
            .found = found,
        } });
    }
    return .{ .notes = out.items, .words = out.items.len, .places = places };
}

fn lastOf(xs: []const i64) i64 {
    var m: i64 = 0;
    for (xs) |x| m = @max(m, x);
    return m;
}

/// `{"words":N,"places":M,"notes":[{"path","note":Save}]}`
pub fn migrationJson(a: Allocator, mig: Migration) Allocator.Error![]const u8 {
    var out: Writer.Allocating = .init(a);
    var s: json.Stringify = .{ .writer = &out.writer, .options = .{ .emit_null_optional_fields = false } };
    s.write(mig) catch return error.OutOfMemory;
    return out.written();
}

// --- Reading the folder ---

pub const File = struct { path: []const u8, data: []const u8 };

pub const Write = struct { path: []const u8, text: []const u8 };

pub const Folder = struct {
    notes: []const struct { path: []const u8, note: Note },
    /// Conflict copies merged into their note: write these, then delete `deletes`.
    writes: []const Write,
    deletes: []const []const u8,
    /// .md files that aren't notes (no front matter, no title).
    skipped: []const []const u8,
};

/// Read every note; fold each conflict copy into its note (the newer
/// `changed` wins per field, places and tags are joined).
pub fn readFolder(a: Allocator, files: []const File) Allocator.Error!Folder {
    const Group = struct { files: std.ArrayList(File) = .empty };
    var groups: std.array_hash_map.String(Group) = .empty;
    var skipped: std.ArrayList([]const u8) = .empty;
    for (files) |f| {
        if (!std.mem.endsWith(u8, f.path, ".md")) continue;
        const key = (try conflictOriginal(a, f.path)) orelse f.path;
        const gop = try groups.getOrPut(a, key);
        if (!gop.found_existing) gop.value_ptr.* = .{};
        try gop.value_ptr.files.append(a, f);
    }

    var notes: std.ArrayList(@typeInfo(@FieldType(Folder, "notes")).pointer.child) = .empty;
    var writes: std.ArrayList(Write) = .empty;
    var deletes: std.ArrayList([]const u8) = .empty;
    for (groups.keys(), groups.values()) |path, g| {
        var parsed: std.ArrayList(Note) = .empty;
        for (g.files.items) |f| {
            const n = try parse(a, f.data);
            if (n == null or n.?.title.len == 0) {
                try skipped.append(a, f.path);
                continue;
            }
            try parsed.append(a, n.?);
        }
        if (parsed.items.len == 0) continue;
        const merged = try mergeNotes(a, parsed.items);
        try notes.append(a, .{ .path = path, .note = merged });
        if (g.files.items.len > 1 or !std.mem.eql(u8, g.files.items[0].path, path)) {
            try writes.append(a, .{ .path = path, .text = try render(a, merged) });
            for (g.files.items) |f| if (!std.mem.eql(u8, f.path, path)) try deletes.append(a, f.path);
        }
    }
    return .{ .notes = notes.items, .writes = writes.items, .deletes = deletes.items, .skipped = skipped.items };
}

fn mergeNotes(a: Allocator, list: []const Note) Allocator.Error!Note {
    var win = list[0];
    for (list[1..]) |n| if (msOf(n.changed) > msOf(win.changed)) {
        win = n;
    };
    var out = win;
    var tags: std.ArrayList([]const u8) = .empty;
    var found: std.ArrayList(Found) = .empty;
    for (list) |n| {
        if (n.added.len > 0 and (out.added.len == 0 or msOf(n.added) < msOf(out.added))) out.added = n.added;
        if (n.number > 0 and (out.number == 0 or n.number < out.number)) out.number = n.number;
        for (n.tags) |t| if (!contains(tags.items, t)) try tags.append(a, t);
        for (n.found) |f| if (!hasPlace(found.items, f)) try found.append(a, f);
    }
    std.mem.sort(Found, found.items, {}, struct {
        fn lt(_: void, x: Found, y: Found) bool {
            return msOf(x.added) < msOf(y.added);
        }
    }.lt);
    out.tags = tags.items;
    out.found = found.items;
    return out;
}

/// `{"notes":[…],"writes":[{"path","text"}],"deletes":[…],"skipped":[…]}`;
/// each note: path, title, lang, reading, meaning, added, changed,
/// added_ms, changed_ms, device, number, put_away, tags, found[{added,
/// added_ms, sentence, at, source, path, device}]. Newest `changed` first.
pub fn folderJson(a: Allocator, f: Folder) Allocator.Error![]const u8 {
    const Entry = @typeInfo(@FieldType(Folder, "notes")).pointer.child;
    const sorted = try a.dupe(Entry, f.notes);
    std.mem.sort(Entry, sorted, {}, struct {
        fn lt(_: void, x: Entry, y: Entry) bool {
            const a_ = msOf(x.note.changed);
            const b_ = msOf(y.note.changed);
            if (a_ != b_) return a_ > b_;
            return std.mem.order(u8, x.path, y.path) == .lt;
        }
    }.lt);
    var out: Writer.Allocating = .init(a);
    var s: json.Stringify = .{ .writer = &out.writer };
    writeFolder(&s, sorted, f) catch return error.OutOfMemory;
    return out.written();
}

fn writeFolder(s: *json.Stringify, notes: anytype, f: Folder) json.Stringify.Error!void {
    try s.beginObject();
    try s.objectField("notes");
    try s.beginArray();
    for (notes) |e| {
        const n = e.note;
        try s.beginObject();
        inline for (.{ "path", "title", "lang", "reading", "meaning", "added", "changed", "device" }, .{ e.path, n.title, n.lang, n.reading, n.meaning, n.added, n.changed, n.device }) |k, v| {
            try s.objectField(k);
            try s.write(v);
        }
        try s.objectField("added_ms");
        try s.write(msOf(n.added));
        try s.objectField("changed_ms");
        try s.write(msOf(n.changed));
        try s.objectField("number");
        try s.write(n.number);
        try s.objectField("put_away");
        try s.write(n.put_away);
        try s.objectField("tags");
        try s.write(n.tags);
        try s.objectField("found");
        try s.beginArray();
        for (n.found) |p| {
            try s.beginObject();
            inline for (.{ "added", "sentence", "source", "path", "device" }, .{ p.added, p.sentence, p.source, p.path, p.device }) |k, v| {
                try s.objectField(k);
                try s.write(v);
            }
            try s.objectField("added_ms");
            try s.write(msOf(p.added));
            if (p.at) |at| {
                try s.objectField("at");
                try s.write(at);
            }
            try s.endObject();
        }
        try s.endArray();
        try s.endObject();
    }
    try s.endArray();
    try s.objectField("writes");
    try s.write(f.writes);
    try s.objectField("deletes");
    try s.write(f.deletes);
    try s.objectField("skipped");
    try s.write(f.skipped);
    try s.endObject();
}

/// Parse the ABI framing: repeated [u32 LE path_len][path][u32 LE data_len][data].
pub fn parseFraming(a: Allocator, buf: []const u8) error{ OutOfMemory, BadFraming }![]File {
    var files: std.ArrayList(File) = .empty;
    var p: usize = 0;
    while (p < buf.len) {
        const path = try takeChunk(buf, &p);
        const data = try takeChunk(buf, &p);
        try files.append(a, .{ .path = path, .data = data });
    }
    return files.items;
}

fn takeChunk(buf: []const u8, p: *usize) error{BadFraming}![]const u8 {
    if (p.* + 4 > buf.len) return error.BadFraming;
    const len = std.mem.readInt(u32, buf[p.*..][0..4], .little);
    p.* += 4;
    if (p.* + len > buf.len) return error.BadFraming;
    defer p.* += len;
    return buf[p.*..][0..len];
}

// --- Tests ---

const testing = std.testing;

fn expectContains(hay: []const u8, needle: []const u8) !void {
    if (std.mem.indexOf(u8, hay, needle) == null) {
        std.debug.print("\nmissing: {s}\nin:\n{s}\n", .{ needle, hay });
        return error.TestExpectedContains;
    }
}

test "dates round-trip with their offset" {
    var buf: [32]u8 = undefined;
    const t = isoToMs("2026-12-09T11:20:00+01:00").?;
    try testing.expectEqual(isoToMs("2026-12-09T10:20:00Z").?, t);
    try testing.expectEqualStrings("2026-12-09T11:20:00+01:00", formatIso(&buf, t, 60));
    try testing.expectEqualStrings("2026-12-09T10:20:00Z", formatIso(&buf, t, 0));
    try testing.expectEqualStrings("2026-12-09T04:50:00-05:30", formatIso(&buf, t, -330));
    try testing.expectEqual(isoToMs("2026-12-09T10:20:00.250Z").?, t + 250);
    try testing.expectEqual(@as(?i64, 0), isoToMs("1970-01-01"));
    try testing.expectEqual(@as(?i64, null), isoToMs("09.12.26"));
    try testing.expectEqualStrings("2024-02-29T00:00:00Z", formatIso(&buf, isoToMs("2024-02-29").?, 0));
}

test "file names: unsafe characters, folder by language, length" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    try testing.expectEqualStrings("zh/画蛇添足.md", try notePath(a, "zh-Hans", "画蛇添足"));
    try testing.expectEqualStrings("de/Herz.md", try notePath(a, "de", "Herz"));
    try testing.expectEqualStrings("en/AC_DC_ what_.md", try notePath(a, "en", "AC/DC: what?"));
    try testing.expectEqualStrings("en/_bashrc.md", try notePath(a, "en", ".bashrc"));
    try testing.expectEqualStrings("en/C_ _x_.md", try notePath(a, "en", "C# [x]..."));
    // 50 × "字" is 150 bytes: cut on a character boundary under 120 with ".md".
    var long: std.ArrayList(u8) = .empty;
    for (0..50) |_| try long.appendSlice(a, "字");
    const p = try notePath(a, "zh", long.items);
    try testing.expect(p.len - 3 <= max_name);
    try testing.expect(std.unicode.utf8ValidateSlice(p));
}

test "conflict copies are recognised" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    try testing.expectEqualStrings("de/Herz.md", (try conflictOriginal(a, "de/Herz (conflict from Poco, 2026-12-09).md")).?);
    try testing.expectEqualStrings("de/Herz.md", (try conflictOriginal(a, "de/Herz (conflict from Mac, 2026-12-09) (2).md")).?);
    try testing.expectEqual(@as(?[]const u8, null), try conflictOriginal(a, "de/Herz.md"));
    try testing.expectEqual(@as(?[]const u8, null), try conflictOriginal(a, "en/Pi (2).md"));
}

const herz_save = Save{
    .title = "Herz",
    .lang = "de",
    .now = "2026-12-09T11:20:00+01:00",
    .device = "Poco",
    .reading = "/hɛrts/",
    .meaning = "heart",
    .number = 35,
    .found = &.{.{ .sentence = "Er hörte sein Herz in der stillen Wohnung laut schlagen.", .at = .{ 14, 4 }, .source = "[[Der Steppenwolf.pdf#page=34]]" }},
};

test "a new note" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const text = try save(arena.allocator(), null, herz_save);
    try testing.expectEqualStrings(
        \\---
        \\title: Herz
        \\lang: de
        \\reading: /hɛrts/
        \\meaning: heart
        \\sentence: Er hörte sein Herz in der stillen Wohnung laut schlagen.
        \\source: "[[Der Steppenwolf.pdf#page=34]]"
        \\added: 2026-12-09T11:20:00+01:00
        \\changed: 2026-12-09T11:20:00+01:00
        \\device: Poco
        \\number: 35
        \\tags: []
        \\found:
        \\  - added: 2026-12-09T11:20:00+01:00
        \\    sentence: Er hörte sein Herz in der stillen Wohnung laut schlagen.
        \\    at: [14, 4]
        \\    source: "[[Der Steppenwolf.pdf#page=34]]"
        \\    device: Poco
        \\---
        \\
        \\# Herz
        \\
        \\> Er hörte sein **Herz** in der stillen Wohnung laut schlagen.
        \\> — [[Der Steppenwolf.pdf#page=34]] · 2026-12-09
        \\
    , text);
}

test "parse what render wrote" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    const n = (try parse(a, try save(a, null, herz_save))).?;
    try testing.expectEqualStrings("Herz", n.title);
    try testing.expectEqual(@as(i64, 35), n.number);
    try testing.expectEqual(@as(usize, 1), n.found.len);
    try testing.expectEqual([2]i64{ 14, 4 }, n.found[0].at.?);
    try testing.expectEqualStrings("[[Der Steppenwolf.pdf#page=34]]", n.found[0].source);
    try testing.expectEqualStrings("Poco", n.found[0].device);
}

test "saving again adds a place and a quote, keeps the user's text and unknown keys" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    const first = try save(a, null, herz_save);
    // The user adds a key in Obsidian and writes in the body.
    const edited = try std.mem.replaceOwned(u8, a, first, "tags: []\n", "tags: []\nrating: 5\n");
    const with_note = try std.fmt.allocPrint(a, "{s}\nMy own note.\n", .{edited});
    const again = try save(a, with_note, .{
        .title = "Herz",
        .lang = "de",
        .now = "2026-12-10T09:00:00+01:00",
        .device = "Mac",
        .tags = &.{"b1"},
        .found = &.{.{ .sentence = "Das Herz ist ein Muskel.", .at = .{ 4, 4 }, .source = "https://de.wikipedia.org/wiki/Herz" }},
    });
    try expectContains(again, "rating: 5\n");
    try expectContains(again, "My own note.\n\n> Das **Herz** ist ein Muskel.\n> — https://de.wikipedia.org/wiki/Herz · 2026-12-10\n");
    try expectContains(again, "changed: 2026-12-10T09:00:00+01:00\n");
    try expectContains(again, "added: 2026-12-09T11:20:00+01:00\n");
    try expectContains(again, "tags: [b1]\n");
    try expectContains(again, "number: 35\n");
    const n = (try parse(a, again)).?;
    try testing.expectEqual(@as(usize, 2), n.found.len);
    // The same place again adds nothing.
    const same = try save(a, again, .{ .title = "Herz", .lang = "de", .now = "2026-12-11T09:00:00+01:00", .device = "Mac", .found = n.found[1..2] });
    try testing.expectEqual(@as(usize, 2), (try parse(a, same)).?.found.len);
}

test "what Obsidian's property editor writes is read" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const n = (try parse(arena.allocator(),
        \\---
        \\title: "画蛇添足"
        \\lang: zh-Hans
        \\tags:
        \\  - idiom
        \\  - hsk5
        \\sentence: 'it''s already good'
        \\source: https://example.com/a
        \\meaning: >
        \\  to ruin something
        \\  by adding to it
        \\added: 2026-12-09
        \\---
        \\body
        \\
    )).?;
    try testing.expectEqualStrings("画蛇添足", n.title);
    try testing.expectEqualStrings("zh-Hans", n.lang);
    try testing.expectEqual(@as(usize, 2), n.tags.len);
    try testing.expectEqualStrings("hsk5", n.tags[1]);
    try testing.expectEqualStrings("to ruin something by adding to it", n.meaning);
    // A hand-written note's sentence and source are its one place.
    try testing.expectEqual(@as(usize, 1), n.found.len);
    try testing.expectEqualStrings("it's already good", n.found[0].sentence);
    try testing.expectEqualStrings("https://example.com/a", n.found[0].source);
    try testing.expectEqualStrings("body\n", n.body);
}

test "not a note" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    try testing.expectEqual(@as(?Note, null), try parse(arena.allocator(), "# just markdown\n"));
    try testing.expectEqual(@as(?Note, null), try parse(arena.allocator(), "---\ntitle: never closed\n"));
}

test "quoting: text that YAML would read differently is quoted" {
    try testing.expect(plainOk("Herz"));
    try testing.expect(!plainOk("yes"));
    try testing.expect(!plainOk("12"));
    try testing.expect(!plainOk("a: b"));
    try testing.expect(!plainOk("[[x]]"));
    try testing.expect(!plainOk("- x"));
    try testing.expect(!plainOk("say \"hi\""));
}

test "put away and removing a place" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    const text = try save(a, null, herz_save);
    const away = (try edit(a, text, .{ .now = "2026-12-12T08:00:00Z", .put_away = true })).?;
    try expectContains(away, "put_away: true\n");
    try expectContains(away, "changed: 2026-12-12T08:00:00Z\n");
    const gone = (try edit(a, away, .{ .now = "2026-12-12T08:01:00Z", .remove_found = "2026-12-09T11:20:00+01:00" })).?;
    try testing.expectEqual(@as(usize, 0), (try parse(a, gone)).?.found.len);
    // The body is the user's: its quote stays.
    try expectContains(gone, "> Er hörte sein **Herz**");
}

test "a conflict copy is merged into its note and deleted" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    const base = try save(a, null, herz_save);
    const phone = try save(a, base, .{ .title = "Herz", .lang = "de", .now = "2026-12-10T10:00:00+01:00", .device = "Poco", .found = &.{.{ .sentence = "phone sentence" }} });
    const mac = try save(a, base, .{ .title = "Herz", .lang = "de", .now = "2026-12-10T09:00:00+01:00", .device = "Mac", .tags = &.{"b1"}, .found = &.{.{ .sentence = "mac sentence" }} });
    const f = try readFolder(a, &.{
        .{ .path = "de/Herz.md", .data = phone },
        .{ .path = "de/Herz (conflict from Mac, 2026-12-10).md", .data = mac },
        .{ .path = "de/Notes.md", .data = "no front matter" },
        .{ .path = "README.md", .data = "---\nnot: a word\n---\n" },
    });
    try testing.expectEqual(@as(usize, 1), f.notes.len);
    const n = f.notes[0].note;
    try testing.expectEqualStrings("de/Herz.md", f.notes[0].path);
    try testing.expectEqual(@as(usize, 3), n.found.len); // base + phone + mac
    try testing.expectEqualStrings("2026-12-10T10:00:00+01:00", n.changed); // phone is newer
    try testing.expectEqualStrings("b1", n.tags[0]);
    try testing.expectEqual(@as(usize, 1), f.writes.len);
    try testing.expectEqualStrings("de/Herz (conflict from Mac, 2026-12-10).md", f.deletes[0]);
    try testing.expectEqual(@as(usize, 2), f.skipped.len);
    const out = try folderJson(a, f);
    try expectContains(out, "\"path\":\"de/Herz.md\",\"title\":\"Herz\"");
    try expectContains(out, "\"at\":[14,4]");
}

test "a lone conflict copy (its original deleted) becomes the note" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    const f = try readFolder(a, &.{.{ .path = "de/Herz (conflict from Mac, 2026-12-10).md", .data = try save(a, null, herz_save) }});
    try testing.expectEqualStrings("de/Herz.md", f.notes[0].path);
    try testing.expectEqualStrings("de/Herz.md", f.writes[0].path);
    try testing.expectEqual(@as(usize, 1), f.deletes.len);
}

test "save from the JSON the apps send" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    const in = fromJson(SaveIn, a,
        \\{"text":null,"note":{"title":"了","lang":"zh-Hans","now":"2026-12-09T12:00:00+01:00","device":"Poco",
        \\"reading":"le","number":3,"future":1,"found":[{"sentence":"又去了一次","at":[2,1],"source":"小王子"}]}}
    ).?;
    const text = try save(a, in.text, in.note);
    try expectContains(text, "title: 了\n");
    try expectContains(text, "> 又去**了**一次\n> — 小王子 · 2026-12-09\n");
    const e = fromJson(EditIn, a, "{\"text\":\"---\\ntitle: x\\n---\\n\",\"edit\":{\"now\":\"2026-12-09T12:00:00Z\",\"put_away\":true}}").?;
    try expectContains((try edit(a, e.text, e.edit)).?, "put_away: true\n");
    try testing.expectEqual(@as(?SaveIn, null), fromJson(SaveIn, a, "{\"note\":{}}"));
}

test "the JSONL list becomes one save per word, nothing lost" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    const m = try wordlist.merge(a, &.{
        .{ .device = "web-1", .data =
        \\{"k":"w","id":"zh:画蛇添足","t":1765100000000,"set":{"word":"画蛇添足","lang":"zh"}}
        \\{"k":"s","id":"s1","t":1765100000000,"set":{"w":"zh:画蛇添足","sentence":"再加就是画蛇添足。","at":[4,4],"src":{"kind":"file","name":"chengyu-reader.pdf","page":4}}}
        \\{"k":"w","id":"de:herz","t":1765000000000,"set":{"word":"Herz","lang":"de"}}
        \\{"k":"w","id":"de:weg","t":1765000000001,"set":{"word":"weg","lang":"de"}}
        \\{"k":"w","id":"de:weg","t":1765000000002,"set":{"deleted":true}}
        \\
        },
        .{ .device = "poco-2", .data =
        \\{"k":"s","id":"s2","t":1765200000000,"set":{"w":"zh:画蛇添足","sentence":"second","src":{"kind":"web","name":"example.com","url":"https://example.com/a"}}}
        \\{"k":"s","id":"s3","t":1765200000001,"set":{"w":"de:weg","sentence":"of a deleted word"}}
        \\{"k":"s","id":"s4","t":1765200000002,"set":{"w":"zh:画蛇添足","sentence":"second","src":{"kind":"web","name":"example.com","url":"https://example.com/a"}}}
        \\
        },
    });
    const mig = try fromWordList(a, &m);
    try testing.expectEqual(@as(usize, 2), mig.words);
    try testing.expectEqual(@as(usize, 2), mig.places);
    // Herz was saved first, so it is number 1.
    try testing.expectEqualStrings("de/Herz.md", mig.notes[0].path);
    try testing.expectEqual(@as(i64, 1), mig.notes[0].note.number);
    const zh = mig.notes[1].note;
    try testing.expectEqualStrings("zh/画蛇添足.md", mig.notes[1].path);
    try testing.expectEqualStrings("zh-Hans", zh.lang);
    try testing.expectEqualStrings("[[chengyu-reader.pdf#page=4]]", zh.found[0].source);
    try testing.expectEqualStrings("https://example.com/a", zh.found[1].source);
    try testing.expectEqualStrings("poco-2", zh.found[1].device);
    try testing.expectEqualStrings("2025-12-07T09:33:20Z", zh.added);
    const text = try save(a, null, zh);
    try expectContains(text, "> 再加就是**画蛇添足**。\n> — [[chengyu-reader.pdf#page=4]] · 2025-12-07\n");
    try expectContains(try migrationJson(a, mig), "\"words\":2,\"places\":2");
}

test "edit fills the dictionary copy without changing `changed`" {
    var arena = std.heap.ArenaAllocator.init(std.testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    const text =
        \\---
        \\title: Herz
        \\lang: de
        \\changed: 2026-12-01T10:00:00Z
        \\---
        \\
        \\# Herz
        \\
        \\Mine.
        \\
    ;
    const out = (try edit(a, text, .{ .now = "2026-12-09T12:00:00Z", .reading = "/hɛrts/", .meaning = "heart" })).?;
    try std.testing.expect(std.mem.indexOf(u8, out, "reading: /hɛrts/\nmeaning: heart\n") != null);
    try std.testing.expect(std.mem.indexOf(u8, out, "changed: 2026-12-01T10:00:00Z\n") != null);
    try std.testing.expect(std.mem.endsWith(u8, out, "# Herz\n\nMine.\n"));
    const away = (try edit(a, out, .{ .now = "2026-12-09T12:00:00Z", .put_away = true })).?;
    try std.testing.expect(std.mem.indexOf(u8, away, "changed: 2026-12-09T12:00:00Z\n") != null);
}
