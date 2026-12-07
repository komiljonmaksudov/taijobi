// CC-CEDICT lookup — binary search over compiled dictionary.
//
// Binary format (compiled by scripts/compile-cedict.py):
//   Header:  "CEDI" magic (4 bytes) + count: u32 LE
//   Offsets: count * u32 LE (byte offset into entry table)
//   Entries: each = { simplified_len: u8, pinyin_len: u8, english_len: u16 LE,
//                     simplified bytes, pinyin bytes, english bytes }
//
// Entries sorted by simplified (UTF-8 byte order) for binary search.

const std = @import("std");
const builtin = @import("builtin");
const types = @import("types.zig");
const JsonWriter = types.JsonWriter;
const pinyin = @import("pinyin.zig");

// Embed only when running zig tests. Production iOS + WASM both load at
// runtime via the load() export — keeps the iOS static lib ~18 MB leaner
// and mirrors the PWA "install on demand" UX so a fresh install prompts
// the user instead of silently shipping a dictionary they may not want.
var data: []const u8 = if (builtin.is_test) @embedFile("cedict.bin") else &.{};

pub fn load(ptr: [*]const u8, len: usize) void {
    data = ptr[0..len];
}

pub fn unload() void {
    data = &.{};
}

pub fn isLoaded() bool {
    return data.len > 0;
}

pub const CedictEntry = struct {
    simplified: []const u8,
    pinyin: []const u8,
    english: []const u8,
};

const header_size = 8; // "CEDI" + u32 count

fn getCount() u32 {
    if (data.len < header_size) return 0;
    if (!std.mem.eql(u8, data[0..4], "CEDI")) return 0;
    return std.mem.readInt(u32, data[4..8], .little);
}

fn getOffset(index: u32) u32 {
    const off_start = header_size + index * 4;
    if (off_start + 4 > data.len) return 0;
    return std.mem.readInt(u32, data[off_start..][0..4], .little);
}

fn entryTableStart(count: u32) u32 {
    return @intCast(header_size + count * 4);
}

fn readEntry(count: u32, index: u32) ?CedictEntry {
    const base = entryTableStart(count);
    const off = getOffset(index);
    const pos = base + off;
    if (pos + 4 > data.len) return null;

    const s_len: usize = data[pos];
    const p_len: usize = data[pos + 1];
    const e_len: usize = std.mem.readInt(u16, data[pos + 2 ..][0..2], .little);

    const s_start = pos + 4;
    const p_start = s_start + s_len;
    const e_start = p_start + p_len;
    const e_end = e_start + e_len;

    if (e_end > data.len) return null;

    return .{
        .simplified = data[s_start..][0..s_len],
        .pinyin = data[p_start..][0..p_len],
        .english = data[e_start..][0..e_len],
    };
}

fn getSimplified(count: u32, index: u32) []const u8 {
    const entry = readEntry(count, index) orelse return "";
    return entry.simplified;
}

/// Binary search for exact match by simplified characters.
pub fn lookup(query: []const u8) ?CedictEntry {
    const count = getCount();
    if (count == 0) return null;

    var lo: u32 = 0;
    var hi: u32 = count;
    while (lo < hi) {
        const mid = lo + (hi - lo) / 2;
        const simplified = getSimplified(count, mid);
        const cmp = std.mem.order(u8, simplified, query);
        switch (cmp) {
            .eq => return readEntry(count, mid),
            .lt => lo = mid + 1,
            .gt => hi = mid,
        }
    }
    return null;
}

/// Search for entries matching a prefix or substring. Returns up to max_results.
/// Writes JSON array to buf.
pub fn search(query: []const u8, max_results: u32, buf: []u8) ?[]const u8 {
    const count = getCount();
    if (count == 0 or query.len == 0) return null;

    var w = JsonWriter.init(buf);
    w.writeByte('[');
    var found: u32 = 0;

    // Binary search to find the first entry >= query
    var lo: u32 = 0;
    var hi: u32 = count;
    while (lo < hi) {
        const mid = lo + (hi - lo) / 2;
        const simplified = getSimplified(count, mid);
        if (std.mem.order(u8, simplified, query) == .lt) {
            lo = mid + 1;
        } else {
            hi = mid;
        }
    }

    // Scan forward from the insertion point for prefix matches
    var i = lo;
    while (i < count and found < max_results) : (i += 1) {
        const entry = readEntry(count, i) orelse break;
        if (!std.mem.startsWith(u8, entry.simplified, query)) break;

        if (found > 0) w.writeByte(',');
        writeEntryJson(&w, entry);
        found += 1;
    }

    w.writeByte(']');
    return w.written();
}

/// Pinyin search, with or without tones or spaces: "hua she", "huà shé tiān zú",
/// "hua4she2". Exact matches first, then prefix matches, shortest first.
/// A linear scan (~124k entries): a few ms on a phone.
pub fn searchPinyin(query: []const u8, max_results: u32, buf: []u8) ?[]const u8 {
    const count = getCount();
    if (count == 0) return null;
    var qbuf: [128]u8 = undefined;
    const q = pinyin.normalize(query, &qbuf);
    if (q.len == 0) return null;

    const cap = 256;
    var exact: [cap]u32 = undefined;
    var n_exact: usize = 0;
    var prefix: [cap]u32 = undefined;
    var n_prefix: usize = 0;
    var i: u32 = 0;
    while (i < count) : (i += 1) {
        const e = readEntry(count, i) orelse break;
        var pbuf: [256]u8 = undefined;
        const p = pinyin.normalize(e.pinyin, &pbuf);
        if (std.mem.eql(u8, p, q)) {
            if (n_exact < cap) {
                exact[n_exact] = i;
                n_exact += 1;
            }
        } else if (std.mem.startsWith(u8, p, q) and n_prefix < cap) {
            prefix[n_prefix] = i;
            n_prefix += 1;
        }
    }
    const byLen = struct {
        fn f(c: u32, a: u32, b: u32) bool {
            const ea = readEntry(c, a).?;
            const eb = readEntry(c, b).?;
            return ea.pinyin.len < eb.pinyin.len;
        }
    }.f;
    std.mem.sort(u32, prefix[0..n_prefix], count, byLen);
    return writeIndices(count, &.{ exact[0..n_exact], prefix[0..n_prefix] }, max_results, buf);
}

/// English search: entries with a sense that is the query ("to overdo it"
/// for "overdo it" too, ignoring a leading "to "). Shortest headword first.
pub fn searchEnglish(query: []const u8, max_results: u32, buf: []u8) ?[]const u8 {
    const count = getCount();
    if (count == 0 or query.len < 2) return null;
    const cap = 256;
    var hits: [cap]u32 = undefined;
    var n: usize = 0;
    var i: u32 = 0;
    while (i < count and n < cap) : (i += 1) {
        const e = readEntry(count, i) orelse break;
        var senses = std.mem.splitSequence(u8, e.english, "; ");
        while (senses.next()) |raw| {
            const sense = if (std.mem.startsWith(u8, raw, "to ")) raw[3..] else raw;
            if (std.ascii.eqlIgnoreCase(sense, query) or std.ascii.eqlIgnoreCase(raw, query)) {
                hits[n] = i;
                n += 1;
                break;
            }
        }
    }
    const bySimplified = struct {
        fn f(c: u32, a: u32, b: u32) bool {
            return readEntry(c, a).?.simplified.len < readEntry(c, b).?.simplified.len;
        }
    }.f;
    std.mem.sort(u32, hits[0..n], count, bySimplified);
    return writeIndices(count, &.{hits[0..n]}, max_results, buf);
}

fn writeIndices(count: u32, lists: []const []const u32, max_results: u32, buf: []u8) []const u8 {
    var w = JsonWriter.init(buf);
    w.writeByte('[');
    var found: u32 = 0;
    for (lists) |list| for (list) |idx| {
        if (found == max_results) break;
        const e = readEntry(count, idx) orelse continue;
        if (found > 0) w.writeByte(',');
        writeEntryJson(&w, e);
        found += 1;
    };
    w.writeByte(']');
    return w.written();
}

fn writeEntryJson(w: *JsonWriter, entry: CedictEntry) void {
    w.writeByte('{');
    w.writeKey("simplified");
    w.writeJsonString(entry.simplified);
    w.writeByte(',');
    w.writeKey("pinyin");
    w.writeJsonString(entry.pinyin);
    w.writeByte(',');
    w.writeKey("english");
    w.writeJsonString(entry.english);
    w.writeByte('}');
}

// --- Tests ---

test "cedict binary loaded" {
    const count = getCount();
    // Should have > 100k entries
    try std.testing.expect(count > 100000);
}

test "lookup known word" {
    // 你好 should be in CEDICT
    const result = lookup("\u{4F60}\u{597D}");
    try std.testing.expect(result != null);
    if (result) |entry| {
        try std.testing.expect(entry.pinyin.len > 0);
        try std.testing.expect(entry.english.len > 0);
    }
}

test "lookup unknown returns null" {
    const result = lookup("zzzznotaword");
    try std.testing.expect(result == null);
}

test "pinyin search with and without tones" {
    var buf: [8192]u8 = undefined;
    for ([_][]const u8{ "hua she tian zu", "huà shé tiān zú", "hua4she2tian1zu2" }) |q| {
        const json = searchPinyin(q, 5, &buf).?;
        try std.testing.expect(std.mem.indexOf(u8, json, "\"simplified\":\"画蛇添足\"") != null);
    }
}

test "english search finds a sense" {
    var buf: [8192]u8 = undefined;
    const json = searchEnglish("overdo it", 10, &buf).?;
    try std.testing.expect(std.mem.indexOf(u8, json, "画蛇添足") != null);
}

test "search prefix" {
    var buf: [4096]u8 = undefined;
    const json = search("\u{4F60}", 5, &buf);
    try std.testing.expect(json != null);
    if (json) |j| {
        try std.testing.expect(j.len > 2); // more than "[]"
        try std.testing.expect(j[0] == '[');
    }
}
