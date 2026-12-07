// Chinese sentence split — greedy longest match against CC-CEDICT.
//
// Walks the text once. Inside a run of CJK characters it takes the longest
// prefix of up to MAX_CHARS characters that is a CEDICT headword (4 → 3 → 2),
// else a single character. Outside CJK it groups letters/digits into one
// token and emits everything else (spaces, punctuation) as single tokens.
//
// The tokens cover the input exactly and in order, so a shell can rebuild
// positions by concatenation — no byte offsets cross the ABI (Kotlin counts
// UTF-16, Swift graphemes; neither matches Zig's bytes).
//
// The ported rule is the one the web `/read` route used (deleted 2026-05-25).

const std = @import("std");
const types = @import("types.zig");

pub const MAX_CHARS = 4;

pub const Kind = enum {
    /// CJK token; `hit` says whether it is a dictionary headword.
    zh,
    /// Run of non-CJK letters or digits (Latin, Cyrillic, …).
    word,
    /// Whitespace, punctuation, symbols — one code point each.
    other,
};

pub const Token = struct {
    text: []const u8,
    kind: Kind,
    hit: bool,
};

/// Headword test. Production passes `cedict.lookup != null`; tests pass a set.
pub const IsWord = *const fn ([]const u8) bool;

pub fn isCjk(cp: u21) bool {
    return (cp >= 0x4E00 and cp <= 0x9FFF) or // CJK Unified Ideographs
        (cp >= 0x3400 and cp <= 0x4DBF) or // Extension A
        (cp >= 0x20000 and cp <= 0x2EBEF) or // Extensions B–F
        (cp >= 0xF900 and cp <= 0xFAFF) or // Compatibility Ideographs
        cp == 0x3007; // 〇
}

fn isWordChar(cp: u21) bool {
    if (cp < 0x80) return std.ascii.isAlphanumeric(@intCast(cp)) or cp == '\'' or cp == '-';
    // Latin-1 letters, Latin Extended, Greek, Cyrillic, Arabic: good enough to
    // keep "Fernweh" or "Ärger" in one piece. Fullwidth punctuation (U+3000+)
    // falls through to `other`.
    return (cp >= 0xC0 and cp <= 0x24F and cp != 0xD7 and cp != 0xF7) or
        (cp >= 0x370 and cp <= 0x6FF);
}

fn decodeAt(text: []const u8, i: usize) struct { cp: u21, len: usize } {
    const len = std.unicode.utf8ByteSequenceLength(text[i]) catch return .{ .cp = 0xFFFD, .len = 1 };
    if (i + len > text.len) return .{ .cp = 0xFFFD, .len = 1 };
    const cp = std.unicode.utf8Decode(text[i..][0..len]) catch return .{ .cp = 0xFFFD, .len = 1 };
    return .{ .cp = cp, .len = len };
}

/// Iterator over tokens. No allocation; `next` returns slices of `text`.
pub const Splitter = struct {
    text: []const u8,
    is_word: IsWord,
    pos: usize = 0,

    pub fn next(self: *Splitter) ?Token {
        if (self.pos >= self.text.len) return null;
        const start = self.pos;
        const first = decodeAt(self.text, start);

        if (isCjk(first.cp)) {
            // Collect end offsets of up to MAX_CHARS consecutive CJK chars.
            var ends: [MAX_CHARS]usize = undefined;
            var n: usize = 0;
            var p = start;
            while (n < MAX_CHARS and p < self.text.len) {
                const d = decodeAt(self.text, p);
                if (!isCjk(d.cp)) break;
                p += d.len;
                ends[n] = p;
                n += 1;
            }
            var k = n;
            while (k > 1) : (k -= 1) {
                const cand = self.text[start..ends[k - 1]];
                if (self.is_word(cand)) {
                    self.pos = ends[k - 1];
                    return .{ .text = cand, .kind = .zh, .hit = true };
                }
            }
            const single = self.text[start..ends[0]];
            self.pos = ends[0];
            return .{ .text = single, .kind = .zh, .hit = self.is_word(single) };
        }

        if (isWordChar(first.cp)) {
            var p = start + first.len;
            while (p < self.text.len) {
                const d = decodeAt(self.text, p);
                if (!isWordChar(d.cp)) break;
                p += d.len;
            }
            self.pos = p;
            return .{ .text = self.text[start..p], .kind = .word, .hit = false };
        }

        self.pos = start + first.len;
        return .{ .text = self.text[start..self.pos], .kind = .other, .hit = false };
    }
};

/// `[{"t":"画蛇添足","k":"zh","hit":true}, …]`
pub fn toJson(text: []const u8, is_word: IsWord, buf: []u8) ?[]const u8 {
    var w = types.JsonWriter.init(buf);
    var it = Splitter{ .text = text, .is_word = is_word };
    w.writeByte('[');
    var first = true;
    while (it.next()) |tok| {
        if (!first) w.writeByte(',');
        first = false;
        w.writeByte('{');
        w.writeKey("t");
        w.writeJsonString(tok.text);
        w.writeByte(',');
        w.writeKey("k");
        w.writeJsonString(@tagName(tok.kind));
        w.writeByte(',');
        w.writeKey("hit");
        w.writeStr(if (tok.hit) "true" else "false");
        w.writeByte('}');
    }
    w.writeByte(']');
    if (w.pos >= buf.len) return null; // JsonWriter truncates silently
    return w.written();
}

// --- Tests ---

const test_words = [_][]const u8{ "画蛇添足", "画", "蛇", "否则", "就是", "反而", "北京", "上个月", "上", "个", "月", "一次", "去", "过", "了" };

fn testIsWord(s: []const u8) bool {
    for (test_words) |w| if (std.mem.eql(u8, w, s)) return true;
    return false;
}

fn collect(text: []const u8, out: *[64][]const u8) usize {
    var it = Splitter{ .text = text, .is_word = testIsWord };
    var n: usize = 0;
    while (it.next()) |t| : (n += 1) out[n] = t.text;
    return n;
}

test "idiom in a sentence stays one token" {
    var out: [64][]const u8 = undefined;
    const n = collect("否则就是画蛇添足，反而", &out);
    const want = [_][]const u8{ "否则", "就是", "画蛇添足", "，", "反而" };
    try std.testing.expectEqual(want.len, n);
    for (want, 0..) |w, i| try std.testing.expectEqualStrings(w, out[i]);
}

test "longest match wins, unknown char falls back to one" {
    var out: [64][]const u8 = undefined;
    const n = collect("上个月又去了一次", &out);
    const want = [_][]const u8{ "上个月", "又", "去", "了", "一次" };
    try std.testing.expectEqual(want.len, n);
    for (want, 0..) |w, i| try std.testing.expectEqualStrings(w, out[i]);
}

test "mixed text: Latin runs and spaces" {
    var out: [64][]const u8 = undefined;
    const n = collect("Ich war in 北京 2024.", &out);
    const want = [_][]const u8{ "Ich", " ", "war", " ", "in", " ", "北京", " ", "2024", "." };
    try std.testing.expectEqual(want.len, n);
    for (want, 0..) |w, i| try std.testing.expectEqualStrings(w, out[i]);
}

test "umlaut words stay whole" {
    var out: [64][]const u8 = undefined;
    const n = collect("Ärger über Fernweh", &out);
    try std.testing.expectEqual(@as(usize, 5), n);
    try std.testing.expectEqualStrings("Ärger", out[0]);
    try std.testing.expectEqualStrings("über", out[2]);
}

test "tokens cover the input exactly, even invalid UTF-8" {
    const text = "a\xffb画蛇\xe4";
    var it = Splitter{ .text = text, .is_word = testIsWord };
    var total: usize = 0;
    while (it.next()) |t| total += t.text.len;
    try std.testing.expectEqual(text.len, total);
}

test "json" {
    var buf: [512]u8 = undefined;
    const json = toJson("画蛇添足。", testIsWord, &buf).?;
    try std.testing.expectEqualStrings(
        \\[{"t":"画蛇添足","k":"zh","hit":true},{"t":"。","k":"other","hit":false}]
    , json);
}
