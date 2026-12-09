//! taijobi-mcp: the word list and dictionaries on the Mac, for Claude (or any
//! MCP client) over stdio. MCP 2026-07-28 only: stateless, every request
//! carries its version in `_meta`; no initialize handshake.
//!
//!   ~/Eigenheim/Apps/taijobi/words/<lang>/<Word>.md word notes (TAIJOBI_WORDS)
//!   ~/Library/Application Support/taijobi/          device id + dictionaries (TAIJOBI_HOME)
//!   ~/Eigenheim/Dictionaries/*.bin                  dictionaries you add yourself
//!   ~/Eigenheim                                     the synced folder (EIGENHEIM)
//!
//! An old ~/Eigenheim/Taijobi (the folder before 2026-12-09) is moved to
//! Apps/taijobi at start, in one rename, unless TAIJOBI_WORDS is set.
//!
//! `taijobi-mcp --check` prints what it found and exits.

const std = @import("std");
const json = std.json;
const Io = std.Io;
const Allocator = std.mem.Allocator;
const tools = @import("tools.zig");
const text = @import("text.zig");

const log = std.log.scoped(.mcp);

extern fn hanzi_open_dict(path: [*]const u8, len: usize) i32;

const PROTOCOL_VERSION = "2026-07-28";
const SUPPORTED_JSON = "[\"" ++ PROTOCOL_VERSION ++ "\"]";
const SERVER_INFO_JSON = "{\"name\":\"taijobi\",\"version\":\"0.1.0\"}";
const CACHE_HINTS_JSON = "\"ttlMs\":3600000,\"cacheScope\":\"public\"";
const INSTRUCTIONS =
    "taijobi: the user's own word list (words they met while reading, each with its sentence and source) " ++
    "and their dictionaries (CC-CEDICT, Wiktionary German, English, Turkish). Pinyin, meanings, word splits " ++
    "and examples come from lookup_word and split_sentence; do not supply your own. Save words only when the user asks.";

/// Dictionary kinds by magic, in the order libtaijobi numbers them.
const KINDS = [_]struct { magic: []const u8, name: []const u8 }{
    .{ .magic = "CEDI", .name = "Chinese (CC-CEDICT)" },
    .{ .magic = "DCMP", .name = "Chinese characters (Make Me a Hanzi)" },
    .{ .magic = "STRK", .name = "" }, // stroke order: drawn by the app, not needed here
    .{ .magic = "WKE4", .name = "English (Wiktionary)" },
    .{ .magic = "WKD4", .name = "German (Wiktionary)" },
    .{ .magic = "WKT4", .name = "Turkish (Wiktionary)" },
};

const Server = struct {
    io: Io,
    words_dir: []const u8,
    device: []const u8,
    dictionaries: []const []const u8,
    tools_json: []const u8,
};

pub fn main(init: std.process.Init) !void {
    const io = init.io;
    const arena = init.arena.allocator();
    const env = init.environ_map;

    const home = env.get("HOME") orelse {
        log.err("HOME is not set", .{});
        std.process.exit(1);
    };
    const state = env.get("TAIJOBI_HOME") orelse try std.fs.path.join(arena, &.{ home, "Library/Application Support/taijobi" });
    const eigenheim = env.get("EIGENHEIM") orelse try std.fs.path.join(arena, &.{ home, "Eigenheim" });
    const words_dir = env.get("TAIJOBI_WORDS") orelse blk: {
        try moveOld(io, eigenheim);
        break :blk try std.fs.path.join(arena, &.{ eigenheim, "Apps/taijobi/words" });
    };
    var dict_dirs: std.ArrayList([]const u8) = .empty;
    if (env.get("TAIJOBI_DICTS")) |list| {
        var it = std.mem.tokenizeScalar(u8, list, ':');
        while (it.next()) |d| try dict_dirs.append(arena, d);
    } else {
        try dict_dirs.append(arena, try std.fs.path.join(arena, &.{ state, "dictionaries" }));
        try dict_dirs.append(arena, try std.fs.path.join(arena, &.{ eigenheim, "Dictionaries" }));
    }

    const server: Server = .{
        .io = io,
        .words_dir = words_dir,
        .device = try deviceId(io, arena, state),
        .dictionaries = try openDictionaries(io, arena, dict_dirs.items),
        // The tool list is written over several lines in the source; a stdio
        // message must not contain a newline.
        .tools_json = try std.mem.replaceOwned(u8, arena, tools.TOOLS_JSON, "\n", ""),
    };

    var args = init.minimal.args.iterate();
    _ = args.skip();
    if (args.next()) |arg| {
        if (std.mem.eql(u8, arg, "--check")) return check(server, init.gpa);
        log.err("unknown argument: {s} (only --check)", .{arg});
        std.process.exit(2);
    }
    log.info("ready: words in {s}, device {s}, {d} dictionaries", .{ words_dir, server.device, server.dictionaries.len });

    const in_buf = try arena.alloc(u8, 8 << 20);
    var reader = Io.File.stdin().reader(io, in_buf);
    var out_buf: [64 * 1024]u8 = undefined;
    var writer = Io.File.stdout().writer(io, &out_buf);

    while (true) {
        const line = reader.interface.takeDelimiter('\n') catch |err| switch (err) {
            error.StreamTooLong => {
                log.err("a request over 8 MB; stopping", .{});
                std.process.exit(1);
            },
            error.ReadFailed => return,
        } orelse return; // stdin closed: the client is done with us.

        var req: std.heap.ArenaAllocator = .init(init.gpa);
        defer req.deinit();
        const response = handle(server, req.allocator(), line) catch |err| blk: {
            log.err("request failed: {s}", .{@errorName(err)});
            break :blk rpcError(req.allocator(), null, -32603, "Internal error", null) catch continue;
        } orelse continue;
        try writer.interface.writeAll(response);
        try writer.interface.writeByte('\n');
        try writer.interface.flush();
    }
}

/// One JSON-RPC message in, at most one out (none for notifications).
fn handle(srv: Server, a: Allocator, raw: []const u8) !?[]const u8 {
    const line = std.mem.trim(u8, raw, " \t\r");
    if (line.len == 0) return null;
    const parsed = json.parseFromSliceLeaky(json.Value, a, line, .{}) catch
        return try rpcError(a, null, -32700, "Parse error", null);
    if (parsed != .object) return try rpcError(a, null, -32600, "Invalid request", null);
    const obj = parsed.object;
    const method = switch (obj.get("method") orelse return try rpcError(a, null, -32600, "Missing method", null)) {
        .string => |s| s,
        else => return try rpcError(a, null, -32600, "Invalid method", null),
    };
    // No id: a notification (notifications/cancelled and the like). Every
    // request here answers at once, so there is nothing to cancel.
    const id_value = obj.get("id") orelse return null;
    const id = try json.Stringify.valueAlloc(a, id_value, .{});
    const params: ?json.ObjectMap = if (obj.get("params")) |p| (if (p == .object) p.object else null) else null;

    if (std.mem.eql(u8, method, "initialize")) {
        // An initialize-era client. Name the version we speak so it can tell.
        const requested = if (params) |p| (if (p.get("protocolVersion")) |v| (if (v == .string) v.string else null) else null) else null;
        return try unsupported(a, id, requested);
    }
    const meta: ?json.ObjectMap = if (params) |p| (if (p.get("_meta")) |m| (if (m == .object) m.object else null) else null) else null;
    const version = if (meta) |m| (if (m.get("io.modelcontextprotocol/protocolVersion")) |v| (if (v == .string) v.string else null) else null) else null;
    if (version == null) return try rpcError(a, id, -32602, "Missing _meta io.modelcontextprotocol/protocolVersion", null);
    if (!std.mem.eql(u8, version.?, PROTOCOL_VERSION)) return try unsupported(a, id, version);
    if (meta.?.get("io.modelcontextprotocol/clientCapabilities") == null)
        return try rpcError(a, id, -32602, "Missing _meta io.modelcontextprotocol/clientCapabilities", null);

    if (std.mem.eql(u8, method, "server/discover")) {
        const body = try std.fmt.allocPrint(a, "{{\"supportedVersions\":" ++ SUPPORTED_JSON ++
            ",\"capabilities\":{{\"tools\":{{}}}},\"instructions\":{f}," ++ CACHE_HINTS_JSON ++ "}}", .{json.fmt(INSTRUCTIONS, .{})});
        return try result(a, id, body);
    }
    if (std.mem.eql(u8, method, "tools/list")) {
        const list = srv.tools_json;
        return try result(a, id, try std.fmt.allocPrint(a, "{s}," ++ CACHE_HINTS_JSON ++ "}}", .{list[0 .. list.len - 1]}));
    }
    if (std.mem.eql(u8, method, "ping")) return try result(a, id, "{}");
    if (std.mem.eql(u8, method, "tools/call")) {
        const p = params.?;
        const name = switch (p.get("name") orelse return try rpcError(a, id, -32602, "Missing tool name", null)) {
            .string => |s| s,
            else => return try rpcError(a, id, -32602, "Invalid tool name", null),
        };
        const args: ?json.ObjectMap = if (p.get("arguments")) |v| (if (v == .object) v.object else null) else null;
        const ctx: tools.Ctx = .{ .io = srv.io, .a = a, .words_dir = srv.words_dir, .device = srv.device, .dictionaries = srv.dictionaries };
        const out = tools.run(ctx, name, args) catch |err| blk: {
            log.err("{s} failed: {s}", .{ name, @errorName(err) });
            break :blk tools.Outcome{ .text = try std.fmt.allocPrint(a, "The tool failed: {s}", .{@errorName(err)}), .is_error = true };
        } orelse return try rpcError(a, id, -32602, "Unknown tool", null);
        const body = try std.fmt.allocPrint(a, "{{\"content\":[{{\"type\":\"text\",\"text\":{f}}}],\"isError\":{}}}", .{ json.fmt(out.text, .{}), out.is_error });
        return try result(a, id, body);
    }
    return try rpcError(a, id, -32601, "Method not found", null);
}

/// `{"jsonrpc":"2.0","id":…,"result":{"resultType":"complete","_meta":{serverInfo},…}}`
fn result(a: Allocator, id: []const u8, body: []const u8) ![]const u8 {
    const rest = std.mem.trim(u8, body[1 .. body.len - 1], " ");
    return std.fmt.allocPrint(a, "{{\"jsonrpc\":\"2.0\",\"id\":{s},\"result\":{{\"resultType\":\"complete\",\"_meta\":{{\"io.modelcontextprotocol/serverInfo\":{s}}}{s}{s}}}}}", .{ id, SERVER_INFO_JSON, if (rest.len > 0) "," else "", rest });
}

fn rpcError(a: Allocator, id: ?[]const u8, code: i32, message: []const u8, data: ?[]const u8) ![]const u8 {
    return std.fmt.allocPrint(a, "{{\"jsonrpc\":\"2.0\",\"id\":{s},\"error\":{{\"code\":{d},\"message\":{f}{s}{s}}}}}", .{
        id orelse "null", code, json.fmt(message, .{}), if (data != null) ",\"data\":" else "", data orelse "",
    });
}

fn unsupported(a: Allocator, id: []const u8, requested: ?[]const u8) ![]const u8 {
    const data = try std.fmt.allocPrint(a, "{{\"supported\":" ++ SUPPORTED_JSON ++ ",\"requested\":{f}}}", .{json.fmt(requested, .{})});
    return rpcError(a, id, -32022, "Unsupported protocol version (this server speaks " ++ PROTOCOL_VERSION ++ " only)", data);
}

/// Eigenheim keeps app files in Apps/<app>/ (its docs/apps-folder.md). Moves
/// the old Eigenheim/Taijobi there in one rename, so Eigenheim syncs one move
/// and the files keep their dates. Leaves both alone when Apps/taijobi is
/// already there (another device moved it).
fn moveOld(io: Io, eigenheim: []const u8) !void {
    var root = Io.Dir.openDirAbsolute(io, eigenheim, .{}) catch return;
    defer root.close(io);
    var old = root.openDir(io, "Taijobi", .{}) catch return;
    old.close(io);
    if (root.access(io, "Apps/taijobi", .{})) |_| {
        log.warn("both {s}/Taijobi and Apps/taijobi exist; reading only Apps/taijobi", .{eigenheim});
        return;
    } else |_| {}
    try root.createDirPath(io, "Apps");
    try Io.Dir.rename(root, "Taijobi", root, "Apps/taijobi", io);
    log.info("moved {s}/Taijobi to Apps/taijobi", .{eigenheim});
}

/// This Mac's device id, `mac-<8 hex>`, made on first start. It names the
/// Mac in `--check`; notes name their writer "Mac" (tools.zig).
fn deviceId(io: Io, a: Allocator, state: []const u8) ![]const u8 {
    const path = try std.fs.path.join(a, &.{ state, "device" });
    if (Io.Dir.cwd().readFileAlloc(io, path, a, .limited(64))) |id| {
        const trimmed = std.mem.trim(u8, id, " \r\n");
        if (trimmed.len > 0) return trimmed;
    } else |err| if (err != error.FileNotFound) return err;

    var b: [4]u8 = undefined;
    io.random(&b);
    const id = try std.fmt.allocPrint(a, "mac-{x}", .{b});
    try Io.Dir.cwd().createDirPath(io, state);
    const f = try Io.Dir.cwd().createFile(io, path, .{ .exclusive = true });
    defer f.close(io);
    try f.writeStreamingAll(io, id);
    return id;
}

/// Map every taijobi `.bin` in `dirs`, the first of each kind wins (built-in
/// folder before Eigenheim, like the app). Returns their names.
fn openDictionaries(io: Io, a: Allocator, dirs: []const []const u8) ![]const []const u8 {
    var loaded: [KINDS.len]bool = @splat(false);
    var names: std.ArrayList([]const u8) = .empty;
    for (dirs) |dir_path| {
        var dir = Io.Dir.openDirAbsolute(io, dir_path, .{ .iterate = true }) catch continue;
        defer dir.close(io);
        var files: std.ArrayList([]const u8) = .empty;
        var it = dir.iterate();
        while (try it.next(io)) |e| {
            if ((e.kind == .file or e.kind == .sym_link) and std.mem.endsWith(u8, e.name, ".bin")) try files.append(a, try a.dupe(u8, e.name));
        }
        std.mem.sort([]const u8, files.items, {}, struct {
            fn lt(_: void, x: []const u8, y: []const u8) bool {
                return std.mem.order(u8, x, y) == .lt;
            }
        }.lt);
        for (files.items) |name| {
            const kind = kindOf(io, dir, name) orelse {
                log.warn("{s}/{s}: not a taijobi dictionary", .{ dir_path, name });
                continue;
            };
            if (KINDS[kind].name.len == 0 or loaded[kind]) continue;
            const path = try std.fs.path.join(a, &.{ dir_path, name });
            const rc = hanzi_open_dict(path.ptr, path.len);
            if (rc <= 0) {
                log.warn("{s}: can't be opened ({d})", .{ path, rc });
                continue;
            }
            loaded[kind] = true;
            try names.append(a, KINDS[kind].name);
        }
    }
    return names.items;
}

fn kindOf(io: Io, dir: Io.Dir, name: []const u8) ?usize {
    const f = dir.openFile(io, name, .{}) catch return null;
    defer f.close(io);
    var head: [4]u8 = undefined;
    const n = f.readPositionalAll(io, &head, 0) catch return null;
    if (n < 4) return null;
    for (KINDS, 0..) |k, i| if (std.mem.eql(u8, k.magic, &head)) return i;
    return null;
}

fn check(srv: Server, gpa: Allocator) !void {
    var req: std.heap.ArenaAllocator = .init(gpa);
    defer req.deinit();
    const a = req.allocator();
    var out_buf: [4096]u8 = undefined;
    var w = Io.File.stdout().writer(srv.io, &out_buf);
    const o = &w.interface;
    try o.print("device       {s}\nword list    {s}\n", .{ srv.device, srv.words_dir });
    const ctx: tools.Ctx = .{ .io = srv.io, .a = a, .words_dir = srv.words_dir, .device = srv.device, .dictionaries = srv.dictionaries };
    const listed = (try tools.run(ctx, "search_words", null)).?;
    const parsed = try json.parseFromSliceLeaky(json.Value, a, listed.text, .{});
    try o.print("words        {d}\n", .{parsed.object.get("total").?.integer});
    if (srv.dictionaries.len == 0) try o.writeAll("dictionaries none (see README)\n");
    for (srv.dictionaries, 0..) |d, i| try o.print("{s} {s}\n", .{ if (i == 0) "dictionaries" else "            ", d });
    try o.flush();
}

test {
    _ = text;
}
