// German typed without umlauts: "Hauser" → "Häuser", "Strasse" → "Straße",
// "Muenchen" → "München". Variants with the fewest changes come first.

const std = @import("std");

pub const MAX_BYTES = 64;
pub const MAX_VARIANTS = 32;

pub const Variant = struct {
    buf: [MAX_BYTES * 2]u8 = undefined,
    len: usize = 0,
    changes: u8 = 0,

    pub fn slice(self: *const Variant) []const u8 {
        return self.buf[0..self.len];
    }
};

const Swap = struct { from: []const u8, to: []const u8 };

const SWAPS = [_]Swap{
    .{ .from = "ae", .to = "ä" },
    .{ .from = "oe", .to = "ö" },
    .{ .from = "ue", .to = "ü" },
    .{ .from = "Ae", .to = "Ä" },
    .{ .from = "Oe", .to = "Ö" },
    .{ .from = "Ue", .to = "Ü" },
    .{ .from = "ss", .to = "ß" },
    .{ .from = "a", .to = "ä" },
    .{ .from = "o", .to = "ö" },
    .{ .from = "u", .to = "ü" },
    .{ .from = "A", .to = "Ä" },
    .{ .from = "O", .to = "Ö" },
    .{ .from = "U", .to = "Ü" },
};

pub const Variants = struct {
    items: [MAX_VARIANTS]Variant = undefined,
    len: usize = 0,

    pub fn slice(self: *const Variants) []const Variant {
        return self.items[0..self.len];
    }
};

/// All variants with at least one change, fewest changes first. ASCII input
/// only (a word that already has an umlaut was typed with them).
pub fn variants(word: []const u8) Variants {
    var out = Variants{};
    if (word.len == 0 or word.len > MAX_BYTES) return out;
    for (word) |b| if (b >= 0x80) return out;
    // One change, then two, …, so the cap never drops a closer variant.
    var k: u8 = 1;
    while (k <= 4 and out.len < MAX_VARIANTS) : (k += 1) {
        var cur = Variant{};
        walk(word, 0, k, &cur, &out);
    }
    return out;
}

fn walk(word: []const u8, i: usize, k: u8, cur: *Variant, out: *Variants) void {
    if (out.len == MAX_VARIANTS) return;
    if (i == word.len) {
        if (cur.changes == k) {
            out.items[out.len] = cur.*;
            out.len += 1;
        }
        return;
    }
    const saved_len = cur.len;
    const saved_changes = cur.changes;
    if (cur.changes < k) for (SWAPS) |sw| {
        if (!std.mem.startsWith(u8, word[i..], sw.from)) continue;
        @memcpy(cur.buf[cur.len..][0..sw.to.len], sw.to);
        cur.len += sw.to.len;
        cur.changes += 1;
        walk(word, i + sw.from.len, k, cur, out);
        cur.len = saved_len;
        cur.changes = saved_changes;
    };
    cur.buf[cur.len] = word[i];
    cur.len += 1;
    walk(word, i + 1, k, cur, out);
    cur.len = saved_len;
}

fn has(v: Variants, s: []const u8) bool {
    for (v.slice()) |x| if (std.mem.eql(u8, x.slice(), s)) return true;
    return false;
}

test "single vowels, digraphs and ss" {
    try std.testing.expect(has(variants("Hauser"), "Häuser"));
    try std.testing.expect(has(variants("Strasse"), "Straße"));
    try std.testing.expect(has(variants("Muenchen"), "München"));
    try std.testing.expect(has(variants("fur"), "für"));
}

test "fewest changes first" {
    const v = variants("uber");
    try std.testing.expectEqualStrings("über", v.slice()[0].slice());
}

test "no variants for words that already have umlauts or no candidates" {
    try std.testing.expectEqual(@as(usize, 0), variants("Häuser").len);
    try std.testing.expectEqual(@as(usize, 0), variants("Bett").len);
    try std.testing.expectEqual(@as(usize, 0), variants("").len);
}

test "capped, and single changes survive the cap" {
    const v = variants("aouaouaouaouaou");
    try std.testing.expectEqual(@as(usize, MAX_VARIANTS), v.len);
    for (v.slice()[0..15]) |x| try std.testing.expectEqual(@as(u8, 1), x.changes);
}
