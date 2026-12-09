// The word list: one append-only JSONL file per device in
// Eigenheim/Taijobi/words/, merged per field, last writer wins.
// Format and rules: .claude/rules/android.md › "Word list format".

const std = @import("std");
const json = std.json;
const Allocator = std.mem.Allocator;

pub const File = struct {
    device: []const u8,
    data: []const u8,
};

const Version = struct {
    t: i64,
    device: []const u8,

    fn newer(a: Version, b: Version) bool {
        if (a.t != b.t) return a.t > b.t;
        return std.mem.order(u8, a.device, b.device) == .gt;
    }
};

const Field = struct { v: Version, value: json.Value };

pub const Record = struct {
    fields: std.array_hash_map.String(Field) = .empty,
    latest: i64 = 0,
    /// The earliest line, and the device that wrote it (for the move to notes).
    first: i64 = std.math.maxInt(i64),
    first_device: []const u8 = "",

    pub fn get(self: *const Record, name: []const u8) ?json.Value {
        const f = self.fields.get(name) orelse return null;
        return f.value;
    }

    pub fn deleted(self: *const Record) bool {
        const v = self.get("deleted") orelse return false;
        return v == .bool and v.bool;
    }
};

const Kind = enum { w, s };

pub const Merged = struct {
    words: std.array_hash_map.String(Record) = .empty,
    sightings: std.array_hash_map.String(Record) = .empty,
    max_t: i64 = 0,
    skipped: usize = 0,
};

/// Merge all files. Everything lives in `arena`; free it with the arena.
pub fn merge(arena: Allocator, files: []const File) Allocator.Error!Merged {
    var m = Merged{};
    for (files) |file| {
        var rest = file.data;
        // A last line without '\n' is still being written (or synced): skip it.
        while (std.mem.indexOfScalar(u8, rest, '\n')) |nl| {
            const line = std.mem.trim(u8, rest[0..nl], " \r\t");
            rest = rest[nl + 1 ..];
            if (line.len == 0) continue;
            if (!try applyLine(arena, &m, file.device, line)) m.skipped += 1;
        }
    }
    return m;
}

fn applyLine(arena: Allocator, m: *Merged, device: []const u8, line: []const u8) Allocator.Error!bool {
    const parsed = json.parseFromSliceLeaky(json.Value, arena, line, .{}) catch |err| switch (err) {
        error.OutOfMemory => return error.OutOfMemory,
        else => return false,
    };
    if (parsed != .object) return false;
    const obj = parsed.object;
    const k = obj.get("k") orelse return false;
    const id = obj.get("id") orelse return false;
    const t = obj.get("t") orelse return false;
    const set = obj.get("set") orelse return false;
    if (k != .string or id != .string or t != .integer or set != .object) return false;
    if (id.string.len == 0) return false;
    const kind = std.meta.stringToEnum(Kind, k.string) orelse return false;

    const map = switch (kind) {
        .w => &m.words,
        .s => &m.sightings,
    };
    const gop = try map.getOrPut(arena, id.string);
    if (!gop.found_existing) gop.value_ptr.* = .{};
    const rec = gop.value_ptr;

    const v = Version{ .t = t.integer, .device = device };
    var it = set.object.iterator();
    while (it.next()) |e| {
        const f = try rec.fields.getOrPut(arena, e.key_ptr.*);
        if (!f.found_existing or v.newer(f.value_ptr.v)) {
            f.value_ptr.* = .{ .v = v, .value = e.value_ptr.* };
        }
    }
    rec.latest = @max(rec.latest, t.integer);
    if (t.integer < rec.first) {
        rec.first = t.integer;
        rec.first_device = device;
    }
    m.max_t = @max(m.max_t, t.integer);
    return true;
}

/// The `t` for a new line: never behind anything already seen, so an edit made
/// after reading a change wins even when this device's clock is behind.
pub fn nextT(now_ms: i64, max_seen: i64) i64 {
    return @max(now_ms, max_seen + 1);
}

const Entry = struct { id: []const u8, rec: *const Record, sort_t: i64 };

fn byNewest(_: void, a: Entry, b: Entry) bool {
    if (a.sort_t != b.sort_t) return a.sort_t > b.sort_t;
    return std.mem.order(u8, a.id, b.id) == .lt;
}

/// `{"max_t":…,"skipped":…,"words":[{"id","t",<fields>,"sightings":[{"id","t",<fields>}]}]}`
/// Newest first. Deleted words and sightings, sightings of unknown words, and
/// words without a "word" field are left out.
pub fn toJson(arena: Allocator, m: *const Merged) Allocator.Error![]const u8 {
    var by_word: std.array_hash_map.String(std.ArrayList(Entry)) = .empty;
    for (m.sightings.keys(), m.sightings.values()) |id, *rec| {
        if (rec.deleted()) continue;
        const w = rec.get("w") orelse continue;
        if (w != .string) continue;
        const gop = try by_word.getOrPut(arena, w.string);
        if (!gop.found_existing) gop.value_ptr.* = .empty;
        try gop.value_ptr.append(arena, .{ .id = id, .rec = rec, .sort_t = rec.latest });
    }

    var words: std.ArrayList(Entry) = .empty;
    for (m.words.keys(), m.words.values()) |id, *rec| {
        if (rec.deleted() or rec.get("word") == null) continue;
        var t = rec.latest;
        if (by_word.get(id)) |list| for (list.items) |s| {
            t = @max(t, s.sort_t);
        };
        try words.append(arena, .{ .id = id, .rec = rec, .sort_t = t });
    }
    std.mem.sort(Entry, words.items, {}, byNewest);

    var out: std.Io.Writer.Allocating = .init(arena);
    var s: json.Stringify = .{ .writer = &out.writer };
    writeAll(&s, m, words.items, &by_word) catch return error.OutOfMemory;
    return out.written();
}

fn writeAll(
    s: *json.Stringify,
    m: *const Merged,
    words: []const Entry,
    by_word: *std.array_hash_map.String(std.ArrayList(Entry)),
) json.Stringify.Error!void {
    try s.beginObject();
    try s.objectField("max_t");
    try s.write(m.max_t);
    try s.objectField("skipped");
    try s.write(m.skipped);
    try s.objectField("words");
    try s.beginArray();
    for (words) |w| {
        try s.beginObject();
        try writeFields(s, w);
        try s.objectField("sightings");
        try s.beginArray();
        if (by_word.getPtr(w.id)) |list| {
            std.mem.sort(Entry, list.items, {}, byNewest);
            for (list.items) |sight| {
                try s.beginObject();
                try writeFields(s, sight);
                try s.endObject();
            }
        }
        try s.endArray();
        try s.endObject();
    }
    try s.endArray();
    try s.endObject();
}

fn lessThan(_: void, a: []const u8, b: []const u8) bool {
    return std.mem.order(u8, a, b) == .lt;
}

fn writeFields(s: *json.Stringify, e: Entry) json.Stringify.Error!void {
    try s.objectField("id");
    try s.write(e.id);
    try s.objectField("t");
    try s.write(e.sort_t);
    // Sorted, so the output doesn't depend on which file was read first.
    var names: [32][]const u8 = undefined;
    var n: usize = 0;
    for (e.rec.fields.keys()) |name| {
        if (n == names.len) break;
        if (std.mem.eql(u8, name, "id") or std.mem.eql(u8, name, "t") or
            std.mem.eql(u8, name, "sightings") or std.mem.eql(u8, name, "deleted")) continue;
        names[n] = name;
        n += 1;
    }
    std.mem.sort([]const u8, names[0..n], {}, lessThan);
    for (names[0..n]) |name| {
        try s.objectField(name);
        try s.write(e.rec.fields.get(name).?.value);
    }
}

/// Parse the ABI framing: repeated [u32 LE name_len][name][u32 LE data_len][data].
/// The device id is the file name without ".jsonl".
pub fn parseFraming(arena: Allocator, buf: []const u8) error{ OutOfMemory, BadFraming }![]File {
    var files: std.ArrayList(File) = .empty;
    var p: usize = 0;
    while (p < buf.len) {
        const name = try takeChunk(buf, &p);
        const data = try takeChunk(buf, &p);
        const device = if (std.mem.endsWith(u8, name, ".jsonl")) name[0 .. name.len - 6] else name;
        try files.append(arena, .{ .device = device, .data = data });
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

fn mergeJson(arena: Allocator, files: []const File) ![]const u8 {
    const m = try merge(arena, files);
    return toJson(arena, &m);
}

fn expectContains(hay: []const u8, needle: []const u8) !void {
    if (std.mem.indexOf(u8, hay, needle) == null) {
        std.debug.print("\nmissing: {s}\nin: {s}\n", .{ needle, hay });
        return error.TestExpectedContains;
    }
}

test "one device: word with a sighting" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const out = try mergeJson(arena.allocator(), &.{.{ .device = "poco-1", .data =
        \\{"k":"w","id":"zh:了","t":10,"set":{"word":"了","lang":"zh"}}
        \\{"k":"s","id":"s1","t":10,"set":{"w":"zh:了","sentence":"又去了一次","at":[2,1]}}
        \\
    }});
    try testing.expectEqualStrings(
        \\{"max_t":10,"skipped":0,"words":[{"id":"zh:了","t":10,"lang":"zh","word":"了","sightings":[{"id":"s1","t":10,"at":[2,1],"sentence":"又去了一次","w":"zh:了"}]}]}
    , out);
}

test "per field, last writer wins across devices" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const out = try mergeJson(arena.allocator(), &.{
        .{ .device = "poco-1", .data =
        \\{"k":"w","id":"de:fair","t":10,"set":{"word":"fair","lang":"en","note":"phone"}}
        \\{"k":"w","id":"de:fair","t":30,"set":{"lang":"de"}}
        \\
        },
        .{ .device = "mac-1", .data =
        \\{"k":"w","id":"de:fair","t":20,"set":{"note":"mac","lang":"en"}}
        \\
        },
    });
    // note: mac (20) beats phone (10); lang: phone (30) beats mac (20).
    try expectContains(out, "\"note\":\"mac\"");
    try expectContains(out, "\"lang\":\"de\"");
}

test "file order doesn't matter" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const a = File{ .device = "a", .data = "{\"k\":\"w\",\"id\":\"x\",\"t\":5,\"set\":{\"word\":\"x\",\"note\":\"A\"}}\n" };
    const b = File{ .device = "b", .data = "{\"k\":\"w\",\"id\":\"x\",\"t\":7,\"set\":{\"note\":\"B\"}}\n" };
    const ab = try mergeJson(arena.allocator(), &.{ a, b });
    const ba = try mergeJson(arena.allocator(), &.{ b, a });
    try testing.expectEqualStrings(ab, ba);
}

test "same t: the higher device id wins, the same on every device" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const a = File{ .device = "mac-1", .data = "{\"k\":\"w\",\"id\":\"x\",\"t\":5,\"set\":{\"word\":\"x\",\"note\":\"mac\"}}\n" };
    const b = File{ .device = "poco-1", .data = "{\"k\":\"w\",\"id\":\"x\",\"t\":5,\"set\":{\"note\":\"poco\"}}\n" };
    const ab = try mergeJson(arena.allocator(), &.{ a, b });
    const ba = try mergeJson(arena.allocator(), &.{ b, a });
    try testing.expectEqualStrings(ab, ba);
    try expectContains(ab, "\"note\":\"poco\"");
}

test "delete hides the word and its sightings; a newer save brings it back" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const base =
        \\{"k":"w","id":"x","t":1,"set":{"word":"x"}}
        \\{"k":"s","id":"s1","t":1,"set":{"w":"x","sentence":"x y"}}
        \\{"k":"w","id":"x","t":2,"set":{"deleted":true}}
        \\
    ;
    const gone = try mergeJson(arena.allocator(), &.{.{ .device = "a", .data = base }});
    try expectContains(gone, "\"words\":[]");

    const back = try mergeJson(arena.allocator(), &.{
        .{ .device = "a", .data = base },
        .{ .device = "b", .data = "{\"k\":\"w\",\"id\":\"x\",\"t\":3,\"set\":{\"deleted\":false}}\n" },
    });
    try expectContains(back, "\"sentence\":\"x y\"");
}

test "a delete that is older than the save loses (clock behind)" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const out = try mergeJson(arena.allocator(), &.{
        .{ .device = "a", .data = "{\"k\":\"w\",\"id\":\"x\",\"t\":100,\"set\":{\"word\":\"x\",\"deleted\":false}}\n" },
        .{ .device = "b", .data = "{\"k\":\"w\",\"id\":\"x\",\"t\":50,\"set\":{\"deleted\":true}}\n" },
    });
    try expectContains(out, "\"word\":\"x\"");
    // nextT keeps a device that saw t=100 ahead of it, whatever its clock says.
    try testing.expectEqual(@as(i64, 101), nextT(50, 100));
    try testing.expectEqual(@as(i64, 200), nextT(200, 100));
}

test "half-written last line, broken lines and unknown kinds are skipped" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const out = try mergeJson(arena.allocator(), &.{.{ .device = "a", .data =
        \\{"k":"w","id":"x","t":1,"set":{"word":"x"}}
        \\not json
        \\{"k":"q","id":"x","t":1,"set":{}}
        \\{"k":"w","id":"x","t":"2","set":{"note":"t must be a number"}}
        \\
        \\{"k":"w","id":"x","t":9,"set":{"note":"half
    }});
    try expectContains(out, "\"skipped\":3");
    try expectContains(out, "\"max_t\":1");
    try testing.expect(std.mem.indexOf(u8, out, "note") == null);
}

test "unknown fields are kept" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const out = try mergeJson(arena.allocator(), &.{.{ .device = "a", .data = "{\"k\":\"w\",\"id\":\"x\",\"t\":1,\"set\":{\"word\":\"x\",\"future\":{\"a\":[1,2]}}}\n" }});
    try expectContains(out, "\"future\":{\"a\":[1,2]}");
}

test "sighting of an unknown word is left out; word found in two places" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const out = try mergeJson(arena.allocator(), &.{
        .{ .device = "a", .data =
        \\{"k":"w","id":"x","t":1,"set":{"word":"x"}}
        \\{"k":"s","id":"s1","t":1,"set":{"w":"x","sentence":"one"}}
        \\{"k":"s","id":"s9","t":1,"set":{"w":"nope","sentence":"orphan"}}
        \\
        },
        .{ .device = "b", .data =
        \\{"k":"s","id":"s2","t":4,"set":{"w":"x","sentence":"two"}}
        \\
        },
    });
    try testing.expect(std.mem.indexOf(u8, out, "orphan") == null);
    // newest sighting first, and the word's t is its newest sighting
    try expectContains(out, "\"t\":4,\"word\":\"x\",\"sightings\":[{\"id\":\"s2\"");
}

test "words sorted newest first" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const out = try mergeJson(arena.allocator(), &.{.{ .device = "a", .data =
        \\{"k":"w","id":"old","t":1,"set":{"word":"old"}}
        \\{"k":"w","id":"new","t":2,"set":{"word":"new"}}
        \\
    }});
    try testing.expect(std.mem.indexOf(u8, out, "\"new\"").? < std.mem.indexOf(u8, out, "\"old\"").?);
}

test "framing" {
    var arena: std.heap.ArenaAllocator = .init(testing.allocator);
    defer arena.deinit();
    const buf = "\x0c\x00\x00\x00poco-1.jsonl\x02\x00\x00\x00{}" ++ "\x05\x00\x00\x00mac-1\x00\x00\x00\x00";
    const files = try parseFraming(arena.allocator(), buf);
    try testing.expectEqual(@as(usize, 2), files.len);
    try testing.expectEqualStrings("poco-1", files[0].device);
    try testing.expectEqualStrings("{}", files[0].data);
    try testing.expectEqualStrings("mac-1", files[1].device);
    try testing.expectError(error.BadFraming, parseFraming(arena.allocator(), "\x09\x00\x00\x00abc"));
}
