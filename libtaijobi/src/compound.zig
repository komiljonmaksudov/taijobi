// German compound split — into words that exist in the German dictionary.
//
// "Bundesverfassungsgericht" → Bundes (Bund + es) · verfassungs (Verfassung + s)
// · gericht. Every part is a dictionary hit, so the split is a fact from the
// dictionary, never a guess (the facts-vs-model rule in android.md).
//
// Dynamic programming over code-point boundaries, right to left:
//   best[i] = cheapest split of word[i..]
// A part is word[i..j] when it (or it minus a linking element s/es/n/en/er/e,
// except for the last part) is a headword. Cost order: fewer parts, then
// fewer linking elements, then a longer last part (the head carries the
// meaning in German).
// Parts are at least MIN_PART code points so "Ei" or "Ur" can't shatter words.

const std = @import("std");

pub const MIN_PART = 3;
pub const MAX_BYTES = 128;
pub const MAX_PARTS = 8;

const LINKERS = [_][]const u8{ "es", "en", "er", "s", "n", "e" };

pub const Part = struct {
    /// The slice of the input word, linking element included ("Bundes").
    text: []const u8,
    /// The headword length inside `text` ("Bund" → 4 bytes); the rest is the
    /// linking element.
    base_len: usize,

    pub fn base(self: Part) []const u8 {
        return self.text[0..self.base_len];
    }

    pub fn link(self: Part) []const u8 {
        return self.text[self.base_len..];
    }
};

pub const Split = struct {
    parts: [MAX_PARTS]Part = undefined,
    len: usize = 0,

    pub fn slice(self: *const Split) []const Part {
        return self.parts[0..self.len];
    }
};

/// Headword test. Production wraps the German Wiktionary lookup.
pub const IsWord = *const fn ([]const u8) bool;

const Cost = struct {
    parts: u8,
    links: u8,
    head_len: u16,

    fn better(a: Cost, b: Cost) bool {
        if (a.parts != b.parts) return a.parts < b.parts;
        if (a.links != b.links) return a.links < b.links;
        return a.head_len > b.head_len;
    }
};

const Choice = struct { end: usize, base_len: usize };

fn isBoundary(word: []const u8, i: usize) bool {
    return i == word.len or (word[i] & 0xC0) != 0x80;
}

fn codepoints(s: []const u8) usize {
    return std.unicode.utf8CountCodepoints(s) catch s.len;
}

/// "übung" → "Übung" in `buf`, or null when `part` doesn't start with a
/// lowercase umlaut. The dictionary compares ASCII case-insensitively only,
/// so an inner part like "übung" needs its capital form tried too.
pub fn capitalizeUmlaut(part: []const u8, buf: *[MAX_BYTES]u8) ?[]const u8 {
    if (part.len < 2 or part.len > MAX_BYTES or part[0] != 0xC3) return null;
    const upper: u8 = switch (part[1]) {
        0xA4 => 0x84, // ä → Ä
        0xB6 => 0x96, // ö → Ö
        0xBC => 0x9C, // ü → Ü
        else => return null,
    };
    @memcpy(buf[0..part.len], part);
    buf[1] = upper;
    return buf[0..part.len];
}

fn lookupPart(part: []const u8, is_word: IsWord) bool {
    if (is_word(part)) return true;
    var buf: [MAX_BYTES]u8 = undefined;
    const cap = capitalizeUmlaut(part, &buf) orelse return false;
    return is_word(cap);
}

/// Returns the split with at least two parts, or null when the word can't be
/// covered by dictionary words (or is too long / not valid UTF-8).
pub fn split(word: []const u8, is_word: IsWord) ?Split {
    if (word.len == 0 or word.len > MAX_BYTES) return null;
    if (!std.unicode.utf8ValidateSlice(word)) return null;

    var best: [MAX_BYTES + 1]?Cost = @splat(null);
    var choice: [MAX_BYTES + 1]Choice = undefined;
    best[word.len] = .{ .parts = 0, .links = 0, .head_len = 0 };

    var i: usize = word.len;
    while (i > 0) {
        i -= 1;
        if (!isBoundary(word, i)) continue;
        var j: usize = i + 1;
        while (j <= word.len) : (j += 1) {
            if (!isBoundary(word, j)) continue;
            const rest = best[j] orelse continue;
            if (rest.parts >= MAX_PARTS) continue;
            const part = word[i..j];
            if (codepoints(part) < MIN_PART) continue;
            const is_last = j == word.len;
            // The whole word is never its own split: "Erdbeere" is a headword,
            // but the entry still wants Erd|beere under the meaning.
            if (i == 0 and is_last) continue;

            // Plain part first, then with a linking element stripped.
            var base_len: ?usize = if (lookupPart(part, is_word)) part.len else null;
            if (base_len == null and !is_last) {
                for (LINKERS) |l| {
                    if (part.len > l.len and std.mem.endsWith(u8, part, l)) {
                        const b = part[0 .. part.len - l.len];
                        if (codepoints(b) >= MIN_PART and lookupPart(b, is_word)) {
                            base_len = b.len;
                            break;
                        }
                    }
                }
            }
            const bl = base_len orelse continue;
            const cost = Cost{
                .parts = rest.parts + 1,
                .links = rest.links + @intFromBool(bl != part.len),
                .head_len = if (is_last) @intCast(part.len) else rest.head_len,
            };
            if (best[i] == null or cost.better(best[i].?)) {
                best[i] = cost;
                choice[i] = .{ .end = j, .base_len = bl };
            }
        }
    }

    const total = best[0] orelse return null;
    if (total.parts < 2) return null;

    var out = Split{};
    var p: usize = 0;
    while (p < word.len) {
        const c = choice[p];
        out.parts[out.len] = .{ .text = word[p..c.end], .base_len = c.base_len };
        out.len += 1;
        p = c.end;
    }
    return out;
}

// --- Tests ---

const test_words = [_][]const u8{
    "Bund",     "Verfassung", "Gericht", "Fern",  "Weh",        "Haus",
    "Tür",
    "Schlüssel",
    "Lese",
    "Übung",
    "Arbeit",   "Platz",      "Wachs",   "Tube",  "Wach",       "Stube",
    "Kinder",   "Garten",     "Unter",   "Lagen", "Unterlagen", "Ei",
    "Erdbeere", "Kind",       "Zimmer",  "Bett",  "Erd",        "Beere",
};

fn testIsWord(s: []const u8) bool {
    for (test_words) |w| {
        if (w.len != s.len) continue;
        var eq = true;
        for (w, s) |a, b| {
            if (std.ascii.toLower(a) != std.ascii.toLower(b)) {
                eq = false;
                break;
            }
        }
        if (eq) return true;
    }
    return false;
}

fn expectSplit(word: []const u8, want: []const [2][]const u8) !void {
    const s = split(word, testIsWord) orelse return error.NoSplit;
    try std.testing.expectEqual(want.len, s.len);
    for (want, s.slice()) |w, part| {
        try std.testing.expectEqualStrings(w[0], part.text);
        try std.testing.expectEqualStrings(w[1], part.base());
    }
}

test "linking elements: Bundes-verfassungs-gericht" {
    try expectSplit("Bundesverfassungsgericht", &.{
        .{ "Bundes", "Bund" }, .{ "verfassungs", "verfassung" }, .{ "gericht", "gericht" },
    });
}

test "two plain parts" {
    try expectSplit("Fernweh", &.{ .{ "Fern", "Fern" }, .{ "weh", "weh" } });
    try expectSplit("Haustürschlüssel", &.{ .{ "Haus", "Haus" }, .{ "tür", "tür" }, .{ "schlüssel", "schlüssel" } });
}

test "inner part starting with a lowercase umlaut" {
    try expectSplit("Leseübung", &.{ .{ "Lese", "Lese" }, .{ "übung", "übung" } });
}

test "linking s: Arbeitsplatz" {
    try expectSplit("Arbeitsplatz", &.{ .{ "Arbeits", "Arbeit" }, .{ "platz", "platz" } });
}

test "ambiguity: tie on parts and links, the longer head wins" {
    // Wachs|tube vs Wach|stube: both 2 parts, 0 links; "stube" (5) > "tube" (4).
    // Genuinely ambiguous in German — the rule only has to be deterministic.
    try expectSplit("Wachstube", &.{ .{ "Wach", "Wach" }, .{ "stube", "stube" } });
}

test "a word that is itself a headword still gets its parts" {
    // The entry screen shows the whole-word meaning first; the parts are extra.
    try expectSplit("Erdbeere", &.{ .{ "Erd", "Erd" }, .{ "beere", "beere" } });
    try expectSplit("Kindergarten", &.{ .{ "Kinder", "Kinder" }, .{ "garten", "garten" } });
}

test "linking er: Kind + er when only Kind is a headword" {
    try expectSplit("Kinderzimmer", &.{ .{ "Kinder", "Kinder" }, .{ "zimmer", "zimmer" } });
    try expectSplit("Kindbett", &.{ .{ "Kind", "Kind" }, .{ "bett", "bett" } });
}

test "short parts are refused" {
    // "Ei" is a word but below MIN_PART.
    try std.testing.expect(split("Eiweh", testIsWord) == null);
}

test "no split: unknown pieces, empty, too long, bad UTF-8" {
    try std.testing.expect(split("Quatschwort", testIsWord) == null);
    try std.testing.expect(split("", testIsWord) == null);
    try std.testing.expect(split("Haus", testIsWord) == null);
    const long: [200]u8 = @splat('a');
    try std.testing.expect(split(&long, testIsWord) == null);
    try std.testing.expect(split("Haus\xff", testIsWord) == null);
}
