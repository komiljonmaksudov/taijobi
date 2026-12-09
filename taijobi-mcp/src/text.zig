//! Text helpers that must agree byte for byte with the Android app, because
//! they make word ids: `WordList.wordId` is `"$lang:${word.trim().lowercase()}"`
//! in Kotlin. Two devices saving the same word must produce the same id, or
//! the merge keeps two words.

const std = @import("std");
const Allocator = std.mem.Allocator;

/// `lang:word`, with the word trimmed and lowercased the way Kotlin does it.
pub fn wordId(a: Allocator, lang: []const u8, word: []const u8) Allocator.Error![]u8 {
    const low = try lower(a, trim(word));
    return std.fmt.allocPrint(a, "{s}:{s}", .{ lang, low });
}

/// Kotlin's `String.trim()`: drops leading and trailing `Char.isWhitespace`.
pub fn trim(s: []const u8) []const u8 {
    var start: usize = 0;
    while (start < s.len) {
        const n = std.unicode.utf8ByteSequenceLength(s[start]) catch break;
        if (start + n > s.len) break;
        const cp = std.unicode.utf8Decode(s[start..][0..n]) catch break;
        if (!isSpace(cp)) break;
        start += n;
    }
    var end = s.len;
    while (end > start) {
        var b = end - 1;
        while (b > start and s[b] & 0xC0 == 0x80) b -= 1;
        const cp = std.unicode.utf8Decode(s[b..end]) catch break;
        if (!isSpace(cp)) break;
        end = b;
    }
    return s[start..end];
}

fn isSpace(cp: u21) bool {
    return switch (cp) {
        0x09...0x0D, 0x1C...0x20, 0x85, 0xA0, 0x1680, 0x2000...0x200A, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000 => true,
        else => false,
    };
}

/// Kotlin's `String.lowercase()` (Locale.ROOT) for the scripts taijobi has
/// dictionaries for, plus Greek and Cyrillic. CJK has no case. Invalid UTF-8
/// is lowercased as ASCII and otherwise left alone.
pub fn lower(a: Allocator, s: []const u8) Allocator.Error![]u8 {
    var cps: std.ArrayList(u21) = .empty;
    defer cps.deinit(a);
    const view = std.unicode.Utf8View.init(s) catch {
        const out = try a.dupe(u8, s);
        for (out) |*c| c.* = std.ascii.toLower(c.*);
        return out;
    };
    var it = view.iterator();
    while (it.nextCodepoint()) |cp| try cps.append(a, cp);

    var out: std.ArrayList(u8) = .empty;
    errdefer out.deinit(a);
    for (cps.items, 0..) |cp, i| {
        if (cp == 0x130) {
            // İ → i + combining dot above, as Java does outside the Turkish locale.
            try out.appendSlice(a, "i\u{307}");
            continue;
        }
        var l = lowerCp(cp);
        if (cp == 0x3A3) {
            // Σ is ς at the end of a word: after a letter, not before one.
            const after_letter = i > 0 and isLetter(cps.items[i - 1]);
            const before_letter = i + 1 < cps.items.len and isLetter(cps.items[i + 1]);
            if (after_letter and !before_letter) l = 0x3C2;
        }
        var buf: [4]u8 = undefined;
        const n = std.unicode.utf8Encode(l, &buf) catch unreachable;
        try out.appendSlice(a, buf[0..n]);
    }
    return out.toOwnedSlice(a);
}

fn isLetter(cp: u21) bool {
    if (cp < 0x80) return std.ascii.isAlphabetic(@intCast(cp));
    return cp >= 0xC0 and cp != 0xD7 and cp != 0xF7;
}

fn lowerCp(cp: u21) u21 {
    return switch (cp) {
        'A'...'Z' => cp + 32,
        0xC0...0xD6, 0xD8...0xDE => cp + 32,
        // Latin Extended-A: pairs, upper first.
        0x100...0x137, 0x14A...0x177 => if (cp % 2 == 0) cp + 1 else cp,
        0x139...0x148, 0x179...0x17E => if (cp % 2 == 1) cp + 1 else cp,
        0x178 => 0xFF,
        0x1E9E => 0xDF,
        0x1E00...0x1E95, 0x1EA0...0x1EFF => if (cp % 2 == 0) cp + 1 else cp,
        // Greek.
        0x386 => 0x3AC,
        0x388...0x38A => cp + 37,
        0x38C => 0x3CC,
        0x38E, 0x38F => cp + 63,
        0x391...0x3A1, 0x3A3...0x3AB => cp + 32,
        // Cyrillic.
        0x400...0x40F => cp + 80,
        0x410...0x42F => cp + 32,
        0x460...0x481, 0x48A...0x4BF => if (cp % 2 == 0) cp + 1 else cp,
        else => cp,
    };
}

/// Where `word` first occurs in `sentence`, ignoring case, as
/// `[start, length]` in code points (what the app stores in `at`).
pub fn findAt(a: Allocator, sentence: []const u8, word: []const u8) Allocator.Error!?[2]usize {
    const s = try lower(a, sentence);
    const w = try lower(a, trim(word));
    if (w.len == 0) return null;
    const byte = std.mem.indexOf(u8, s, w) orelse return null;
    // Lowercasing İ adds a code point, so count in the lowered text; the
    // same lowering is all a reader of `at` has to undo.
    const start = std.unicode.utf8CountCodepoints(s[0..byte]) catch return null;
    const len = std.unicode.utf8CountCodepoints(w) catch return null;
    return .{ start, len };
}

/// True if `s` holds a CJK ideograph (then the dictionary is CC-CEDICT).
pub fn hasCjk(s: []const u8) bool {
    const view = std.unicode.Utf8View.init(s) catch return false;
    var it = view.iterator();
    while (it.nextCodepoint()) |cp| switch (cp) {
        0x3400...0x4DBF, 0x4E00...0x9FFF, 0xF900...0xFAFF, 0x20000...0x2FA1F => return true,
        else => {},
    };
    return false;
}

/// A random UUID v4 string, like `UUID.randomUUID()` on the phone.
pub fn uuid(io: std.Io, out: *[36]u8) void {
    var b: [16]u8 = undefined;
    io.random(&b);
    b[6] = (b[6] & 0x0F) | 0x40;
    b[8] = (b[8] & 0x3F) | 0x80;
    const hex = "0123456789abcdef";
    var o: usize = 0;
    for (b, 0..) |byte, i| {
        if (i == 4 or i == 6 or i == 8 or i == 10) {
            out[o] = '-';
            o += 1;
        }
        out[o] = hex[byte >> 4];
        out[o + 1] = hex[byte & 0x0F];
        o += 2;
    }
}

const t = std.testing;

test "ids match Kotlin's trim().lowercase()" {
    var arena: std.heap.ArenaAllocator = .init(t.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    try t.expectEqualStrings("de:herz", try wordId(a, "de", "  Herz\n"));
    try t.expectEqualStrings("de:äpfel", try wordId(a, "de", "Äpfel"));
    try t.expectEqualStrings("de:straße", try wordId(a, "de", "STRAẞE"));
    try t.expectEqualStrings("tr:i\u{307}stanbul", try wordId(a, "tr", "İstanbul"));
    try t.expectEqualStrings("tr:şeker", try wordId(a, "tr", "Şeker"));
    try t.expectEqualStrings("tr:iğdır", try wordId(a, "tr", "Iğdır"));
    try t.expectEqualStrings("zh:画蛇添足", try wordId(a, "zh", "\u{3000}画蛇添足 "));
    try t.expectEqualStrings("ru:москва", try wordId(a, "ru", "МОСКВА"));
    try t.expectEqualStrings("el:οδός", try wordId(a, "el", "ΟΔΌΣ"));
    try t.expectEqualStrings("en:", try wordId(a, "en", "   "));
}

test "at counts code points, ignoring case" {
    var arena: std.heap.ArenaAllocator = .init(t.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    try t.expectEqual([2]usize{ 14, 4 }, (try findAt(a, "Er hörte sein Herz", "herz")) orelse return error.NotFound);
    try t.expectEqual([2]usize{ 2, 4 }, (try findAt(a, "我说画蛇添足了", "画蛇添足")) orelse return error.NotFound);
    try t.expectEqual(@as(?[2]usize, null), try findAt(a, "nothing here", "Herz"));
}

test "cjk and uuid" {
    try t.expect(hasCjk("的"));
    try t.expect(!hasCjk("Herz"));
    var u: [36]u8 = undefined;
    uuid(t.io, &u);
    try t.expectEqual('4', u[14]);
    try t.expectEqual('-', u[8]);
}
