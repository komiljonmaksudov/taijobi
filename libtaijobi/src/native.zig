// Native-only: open a dictionary file by path and map it read-only.
//
// Android reads dictionaries straight from /sdcard/Eigenheim/Dictionaries.
// Copying endict (141 MB) through the Java heap and into the persist arena
// would double the memory and take seconds; mmap costs nothing until a page
// is touched, and a binary search touches ~20 pages.
//
// The kind is read from the magic, never from the file name, so a renamed or
// foreign file can't be loaded as the wrong dictionary.

const std = @import("std");
const c = std.c;

pub const Kind = enum(i32) {
    cedict = 1,
    decomp = 2,
    strokes = 3,
    endict = 4,
    dedict = 5,
    trdict = 6,
};

pub const OpenError = error{ OpenFailed, Empty, MapFailed, UnknownMagic };

pub const Mapped = struct {
    kind: Kind,
    data: []const u8,
};

pub fn kindFromMagic(head: []const u8) ?Kind {
    if (head.len < 4) return null;
    const m = head[0..4];
    if (std.mem.eql(u8, m, "CEDI")) return .cedict;
    if (std.mem.eql(u8, m, "DCMP")) return .decomp;
    if (std.mem.eql(u8, m, "STRK")) return .strokes;
    if (std.mem.eql(u8, m, "WKE3")) return .endict;
    if (std.mem.eql(u8, m, "WKD3")) return .dedict;
    if (std.mem.eql(u8, m, "WKT3")) return .trdict;
    return null;
}

/// Map `path` read-only. The mapping stays for the life of the process
/// (dictionaries are swapped rarely; `unmap` exists for that case).
pub fn mapFile(path: [:0]const u8) OpenError!Mapped {
    const fd = c.open(path.ptr, .{ .ACCMODE = .RDONLY, .CLOEXEC = true });
    if (fd < 0) return error.OpenFailed;
    defer _ = c.close(fd);

    const end = c.lseek(fd, 0, c.SEEK.END);
    if (end <= 0) return error.Empty;
    const size: usize = @intCast(end);

    const ptr = c.mmap(null, size, .{ .READ = true }, .{ .TYPE = .PRIVATE }, fd, 0);
    if (ptr == c.MAP_FAILED) return error.MapFailed;
    const bytes: [*]const u8 = @ptrCast(ptr);
    const data = bytes[0..size];

    const kind = kindFromMagic(data) orelse {
        _ = c.munmap(@ptrCast(@alignCast(@constCast(ptr))), size);
        return error.UnknownMagic;
    };
    return .{ .kind = kind, .data = data };
}

pub fn unmap(data: []const u8) void {
    _ = c.munmap(@ptrCast(@alignCast(@constCast(data.ptr))), data.len);
}

test "kindFromMagic" {
    try std.testing.expectEqual(Kind.cedict, kindFromMagic("CEDI\x00\x00").?);
    try std.testing.expectEqual(Kind.dedict, kindFromMagic("WKD3").?);
    try std.testing.expectEqual(Kind.trdict, kindFromMagic("WKT3").?);
    // Stale v2 Wiktionary files must not load.
    try std.testing.expect(kindFromMagic("WKE2") == null);
    try std.testing.expect(kindFromMagic("CE") == null);
}

test "mapFile reads a real file and refuses unknown ones" {
    const io = std.testing.io;
    var tmp = std.testing.tmpDir(.{});
    defer tmp.cleanup();

    try tmp.dir.writeFile(io, .{ .sub_path = "good.bin", .data = "DCMP\x01\x00\x00\x00rest" });
    try tmp.dir.writeFile(io, .{ .sub_path = "bad.bin", .data = "NOPE1234" });
    try tmp.dir.writeFile(io, .{ .sub_path = "empty.bin", .data = "" });

    var buf: [std.fs.max_path_bytes]u8 = undefined;
    const base_len = try tmp.dir.realPath(io, &buf);
    const base = buf[0..base_len];

    var pbuf: [std.fs.max_path_bytes + 32]u8 = undefined;
    const good = try std.fmt.bufPrintSentinel(&pbuf, "{s}/good.bin", .{base}, 0);
    const m = try mapFile(good);
    defer unmap(m.data);
    try std.testing.expectEqual(Kind.decomp, m.kind);
    try std.testing.expectEqual(@as(usize, 12), m.data.len);

    const bad = try std.fmt.bufPrintSentinel(&pbuf, "{s}/bad.bin", .{base}, 0);
    try std.testing.expectError(error.UnknownMagic, mapFile(bad));
    const empty = try std.fmt.bufPrintSentinel(&pbuf, "{s}/empty.bin", .{base}, 0);
    try std.testing.expectError(error.Empty, mapFile(empty));
    const missing = try std.fmt.bufPrintSentinel(&pbuf, "{s}/missing.bin", .{base}, 0);
    try std.testing.expectError(error.OpenFailed, mapFile(missing));
}
