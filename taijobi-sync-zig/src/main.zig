//! taijobi-sync server (native Zig) — the self-hosted replacement for the
//! Cloudflare Worker in `taijobi-sync/`. Ported from wimg's `wimg-sync-zig/`.
//!
//! Listens on plain HTTP (Caddy terminates TLS in front). Endpoints are
//! wire-compatible with the Worker so clients need no changes:
//!
//!   GET  /health           → "ok"
//!   POST /sync/:key        → {"merged": N}     (LWW upsert of {"rows":[...]})
//!   GET  /sync/:key?since= → {"rows":[...]}    (rows newer than `since`)
//!   GET  /ws/:key          → real-time sync    (broadcasts `changes` frames)
//!   POST /mcp              → MCP JSON-RPC       (10 tools, see mcp.zig)
//!   POST/DELETE /push/subscribe, POST /push/heartbeat → Web Push (Bearer)
//!   + an hourly streak-reminder thread when VAPID_PRIVATE_KEY is set
//!
//! One OS thread per connection. The Worker gave each sync key its own Durable
//! Object; here a mutex-guarded `Registry` tracks the live WebSocket connections
//! per key so an HTTP push (or a WS push) can fan changes out to the others.

const std = @import("std");
const store_mod = @import("store.zig");
const Store = store_mod.Store;
const protocol = @import("protocol.zig");
const mcp = @import("mcp.zig");
const webpush = @import("push.zig");

const Server = std.http.Server;

extern fn getenv(name: [*:0]const u8) ?[*:0]const u8;

const json_headers = [_]std.http.Header{
    .{ .name = "content-type", .value = "application/json" },
    .{ .name = "access-control-allow-origin", .value = "*" },
};
const MAX_BODY = 16 * 1024 * 1024; // 16 MB — generous for a full-sync push

/// Tiny spinlock (same rationale as store.zig — avoid the std.Io async mutex).
const SpinLock = struct {
    locked: std.atomic.Value(bool) = .init(false),
    fn lock(self: *SpinLock) void {
        while (self.locked.cmpxchgWeak(false, true, .acquire, .monotonic) != null) std.atomic.spinLoopHint();
    }
    fn unlock(self: *SpinLock) void {
        self.locked.store(false, .release);
    }
};

/// One live WebSocket connection. Lives on its connection thread's stack; the
/// registry only holds a pointer, removed before that stack unwinds.
const Conn = struct {
    ws: *Server.WebSocket,
    key: []const u8,
    write_lock: SpinLock = .{},

    fn sendOp(self: *Conn, payload: []const u8, op: Server.WebSocket.Opcode) void {
        self.write_lock.lock();
        defer self.write_lock.unlock();
        self.ws.writeMessage(payload, op) catch {};
    }
    fn send(self: *Conn, payload: []const u8) void {
        self.sendOp(payload, .text);
    }
};

const Registry = struct {
    lock: SpinLock = .{},
    conns: std.ArrayList(*Conn) = .empty,
    gpa: std.mem.Allocator,

    fn register(self: *Registry, conn: *Conn) !void {
        self.lock.lock();
        defer self.lock.unlock();
        try self.conns.append(self.gpa, conn);
    }
    fn unregister(self: *Registry, conn: *Conn) void {
        self.lock.lock();
        defer self.lock.unlock();
        for (self.conns.items, 0..) |c, i| {
            if (c == conn) {
                _ = self.conns.swapRemove(i);
                return;
            }
        }
    }
    /// Send `payload` to every live connection of `key` except `exclude`. Holds
    /// the lock across the writes so connections can't be freed mid-broadcast;
    /// fine at one-user / few-device scale.
    fn broadcast(self: *Registry, key: []const u8, payload: []const u8, exclude: ?*Conn) void {
        self.lock.lock();
        defer self.lock.unlock();
        for (self.conns.items) |c| {
            if (c == exclude) continue;
            if (std.mem.eql(u8, c.key, key)) c.send(payload);
        }
    }
};

const Context = struct {
    io: std.Io,
    store: *Store,
    registry: *Registry,
    /// Null when VAPID_PRIVATE_KEY isn't configured (push sending disabled).
    vapid: ?webpush.Vapid = null,
};

/// Start the hourly streak-reminder thread if the VAPID key is configured
/// (same JWK the Worker kept as the `VAPID_PRIVATE_KEY` wrangler secret).
fn startPushCron(gpa: std.mem.Allocator, io: std.Io, store: *Store) ?webpush.Vapid {
    const jwk = getenv("VAPID_PRIVATE_KEY") orelse {
        std.debug.print("push cron disabled: VAPID_PRIVATE_KEY not set\n", .{});
        return null;
    };
    const vapid = webpush.Vapid.fromJwk(gpa, std.mem.span(jwk)) catch |err| {
        std.debug.print("push cron disabled: bad VAPID_PRIVATE_KEY ({s})\n", .{@errorName(err)});
        return null;
    };
    const run_now = getenv("PUSH_CRON_RUN_ON_START") != null;
    const thread = std.Thread.spawn(.{}, webpush.cronThread, .{ gpa, io, store, vapid, run_now }) catch |err| {
        std.debug.print("push cron disabled: {s}\n", .{@errorName(err)});
        return null;
    };
    thread.detach();
    std.debug.print("push cron enabled (VAPID key {s})\n", .{vapid.public_b64[0..12]});
    return vapid;
}

/// `taijobi-sync gen-vapid`: print a new key as a `VAPID_PRIVATE_KEY='…'` env
/// line (stdout, for the env file) and its public key (stderr, for reference).
/// Single quotes: both systemd's EnvironmentFile and `sh` strip unquoted
/// double quotes, which would corrupt the JWK.
/// Run it on the server so the private key never leaves the box.
fn genVapid(io: std.Io) !void {
    var buf: [192]u8 = undefined;
    const jwk = webpush.Vapid.generateJwk(io, &buf);
    const vapid = try webpush.Vapid.fromJwk(std.heap.smp_allocator, jwk);
    var line: [256]u8 = undefined;
    try std.Io.File.stdout().writeStreamingAll(io, try std.fmt.bufPrint(&line, "VAPID_PRIVATE_KEY='{s}'\n", .{jwk}));
    std.debug.print("public key (clients fetch it from GET /push/vapid-public-key): {s}\n", .{&vapid.public_b64});
}

/// One-off migration off this server: decrypt one key's rows from a copy of
/// sync.db and print its lexicon as word list lines (stdout), with counts on
/// stderr. The key is read from stdin so it lands in no argv, history or file.
fn exportWords(gpa: std.mem.Allocator, io: std.Io, db_path: [:0]const u8) !void {
    var in_buf: [4096]u8 = undefined;
    var stdin = std.Io.File.stdin().reader(io, &in_buf);
    const line = (try stdin.interface.takeDelimiter('\n')) orelse return error.NoKey;
    const key = std.mem.trim(u8, line, " \r\t");
    if (key.len == 0) return error.NoKey;

    var store = try Store.open(db_path.ptr);
    defer store.close();
    var out: std.ArrayList(u8) = .empty;
    defer out.deinit(gpa);
    const c = try mcp.exportWords(gpa, &store, key, &out);
    try std.Io.File.stdout().writeStreamingAll(io, out.items);
    std.debug.print(
        "rows {d}: lexicon {d} live + {d} deleted ({d} with context) -> {d} lines; not exported: {d} pack cards, {d} reviews\n",
        .{ c.rows, c.lexicon_live, c.lexicon_deleted, c.with_context, c.lines, c.pack_cards, c.reviews },
    );
}

pub fn main(init: std.process.Init.Minimal) !void {
    const gpa = std.heap.smp_allocator;

    var args = init.args.iterate();
    _ = args.next(); // program name
    if (args.next()) |cmd| {
        if (std.mem.eql(u8, cmd, "gen-vapid")) {
            var gen_threaded = std.Io.Threaded.init(gpa, .{});
            defer gen_threaded.deinit();
            return genVapid(gen_threaded.io());
        }
        if (std.mem.eql(u8, cmd, "export-words")) {
            const db = args.next() orelse {
                std.debug.print("usage: taijobi-sync export-words <copy of sync.db>  (sync key on stdin)\n", .{});
                return error.MissingDatabase;
            };
            var threaded = std.Io.Threaded.init(gpa, .{});
            defer threaded.deinit();
            return exportWords(gpa, threaded.io(), db);
        }
        std.debug.print("usage: taijobi-sync [gen-vapid | export-words <db>]\n", .{});
        return error.UnknownCommand;
    }

    // Defaults match the Caddyfile (reverse_proxy → :8080) and the systemd unit
    // (WorkingDirectory=/var/lib/taijobi, so "sync.db" lands there). Override with
    // PORT / TAIJOBI_SYNC_DB env vars (local dev points the web client at :8787).
    const port: u16 = if (getenv("PORT")) |p|
        std.fmt.parseInt(u16, std.mem.span(p), 10) catch 8080
    else
        8080;
    const db_path: [*:0]const u8 = getenv("TAIJOBI_SYNC_DB") orelse "sync.db";
    // Bind address. Default 0.0.0.0 (LAN-reachable for phone dev); prod sets
    // BIND=127.0.0.1 so only Caddy (same host) can reach it.
    const host: []const u8 = if (getenv("BIND")) |h| std.mem.span(h) else "0.0.0.0";

    var store = try Store.open(db_path);
    defer store.close();

    var registry = Registry{ .gpa = gpa };

    var threaded = std.Io.Threaded.init(gpa, .{});
    defer threaded.deinit();
    const io = threaded.io();

    var ctx = Context{ .io = io, .store = &store, .registry = &registry };
    ctx.vapid = startPushCron(gpa, io, &store);

    const addr = try std.Io.net.IpAddress.parseIp4(host, port);
    var server = try addr.listen(io, .{ .reuse_address = true });
    defer server.deinit(io);

    std.debug.print("taijobi-sync listening on {s}:{d} (db: {s})\n", .{ host, port, db_path });

    while (true) {
        const stream = server.accept(io) catch continue;
        const thread = std.Thread.spawn(.{}, connThread, .{ &ctx, stream }) catch {
            stream.close(io);
            continue;
        };
        thread.detach();
    }
}

fn connThread(ctx: *Context, stream: std.Io.net.Stream) void {
    defer stream.close(ctx.io);

    var read_buf: [64 * 1024]u8 = undefined;
    var write_buf: [64 * 1024]u8 = undefined;
    var sr = stream.reader(ctx.io, &read_buf);
    var sw = stream.writer(ctx.io, &write_buf);
    var http_server = Server.init(&sr.interface, &sw.interface);

    // Keep-alive: serve requests until the client goes away — unless a request
    // upgrades to WebSocket, which then owns the connection for its lifetime.
    while (true) {
        var request = http_server.receiveHead() catch return;
        const path = pathOf(request.head.target);

        if (std.mem.startsWith(u8, path, "/ws/")) {
            switch (request.upgradeRequested()) {
                .websocket => |maybe_key| {
                    handleWebSocket(ctx, &request, maybe_key orelse return, path["/ws/".len..]);
                    return; // connection consumed
                },
                else => {
                    request.respond("expected websocket upgrade", .{ .status = .upgrade_required }) catch return;
                    continue;
                },
            }
        }

        routeRequest(ctx, &request) catch return;
    }
}

fn routeRequest(ctx: *Context, request: *Server.Request) !void {
    const method = request.head.method;
    const target = request.head.target;
    const path = pathOf(target);

    if (method == .OPTIONS) {
        return request.respond("", .{
            .status = .no_content,
            .extra_headers = &.{
                .{ .name = "access-control-allow-origin", .value = "*" },
                .{ .name = "access-control-allow-methods", .value = "GET, POST, DELETE, OPTIONS" },
                .{ .name = "access-control-allow-headers", .value = "Content-Type, Authorization, MCP-Protocol-Version, Mcp-Method, Mcp-Name" },
            },
        });
    }

    if (std.mem.eql(u8, path, "/health")) {
        return request.respond("ok", .{ .status = .ok });
    }

    if (std.mem.startsWith(u8, path, "/sync/")) {
        const key = path["/sync/".len..];
        if (key.len == 0) return request.respond("missing key", .{ .status = .bad_request });
        return switch (method) {
            .POST => handlePush(ctx, request, key),
            .GET => handlePull(ctx, request, key, target),
            else => request.respond("method not allowed", .{ .status = .method_not_allowed }),
        };
    }

    if (std.mem.eql(u8, path, "/mcp")) {
        // MCP 2026-07-28: POST only — the GET stream and DELETE (session
        // teardown) of earlier Streamable HTTP revisions are gone.
        return switch (method) {
            .POST => handleMcp(ctx, request),
            else => request.respond("method not allowed", .{ .status = .method_not_allowed }),
        };
    }

    if (std.mem.eql(u8, path, "/push/subscribe")) {
        return switch (method) {
            .POST => handlePushSubscribe(ctx, request),
            .DELETE => handlePushUnsubscribe(ctx, request),
            else => request.respond("method not allowed", .{ .status = .method_not_allowed }),
        };
    }
    // Clients subscribe with whatever key this returns and re-subscribe when
    // it changes, so the VAPID key can rotate without an app release.
    if (std.mem.eql(u8, path, "/push/vapid-public-key") and method == .GET) {
        const v = ctx.vapid orelse return request.respond("{\"error\":\"push disabled\"}", .{ .status = .not_found, .extra_headers = &json_headers });
        var out: [128]u8 = undefined;
        const body = std.fmt.bufPrint(&out, "{{\"key\":\"{s}\"}}", .{&v.public_b64}) catch unreachable;
        return request.respond(body, .{ .status = .ok, .extra_headers = &json_headers });
    }
    if (std.mem.eql(u8, path, "/push/heartbeat") and method == .POST) {
        return handlePushHeartbeat(ctx, request);
    }

    return request.respond("not found", .{ .status = .not_found });
}

fn handlePush(ctx: *Context, request: *Server.Request, key_path: []const u8) !void {
    const gpa = ctx.registry.gpa;

    // `key_path` points into the connection's read buffer, which the body
    // reader overwrites once the body outgrows it (a full-sync push easily
    // does) — copy it out first or the rows land under garbage bytes.
    var key_buf: [256]u8 = undefined;
    if (key_path.len > key_buf.len) return request.respond("key too long", .{ .status = .bad_request });
    @memcpy(key_buf[0..key_path.len], key_path);
    const key = key_buf[0..key_path.len];

    var body_buf: [16 * 1024]u8 = undefined;
    const reader = request.readerExpectContinue(&body_buf) catch
        return request.respond("bad request", .{ .status = .bad_request });
    const body = reader.allocRemaining(gpa, .limited(MAX_BODY)) catch
        return request.respond("body too large", .{ .status = .payload_too_large });
    defer gpa.free(body);

    var push = protocol.parsePush(gpa, body) catch
        return request.respond("{\"error\":\"invalid body\"}", .{ .status = .bad_request, .extra_headers = &json_headers });
    defer push.deinit();

    const merged = ctx.store.merge(key, push.rows) catch
        return request.respond("{\"error\":\"merge failed\"}", .{ .status = .internal_server_error, .extra_headers = &json_headers });

    logReq("push", key, @intCast(push.rows.len));

    // Fan out to this key's WebSocket listeners. No exclude — the HTTP pusher
    // isn't a socket; clients suppress their own echo via a 2s window.
    broadcastChanges(ctx, gpa, key, push.rows, null);

    var out: [64]u8 = undefined;
    const reply = std.fmt.bufPrint(&out, "{{\"merged\":{d}}}", .{merged}) catch unreachable;
    return request.respond(reply, .{ .status = .ok, .extra_headers = &json_headers });
}

fn handleMcp(ctx: *Context, request: *Server.Request) !void {
    const gpa = ctx.registry.gpa;

    // Bearer token == sync key. Capture before reading the body (the header
    // strings are invalidated once the body reader initializes).
    var key_buf: [256]u8 = undefined;
    var key_len: usize = 0;
    // MCP 2026-07-28 mirrored headers, copied for the same reason.
    var version_buf: [32]u8 = undefined;
    var method_buf: [64]u8 = undefined;
    var name_buf: [256]u8 = undefined;
    var mcp_headers: mcp.Headers = .{};
    var it = request.iterateHeaders();
    while (it.next()) |h| {
        if (std.ascii.eqlIgnoreCase(h.name, "authorization")) {
            if (std.ascii.startsWithIgnoreCase(h.value, "bearer ")) {
                const tok = std.mem.trim(u8, h.value["bearer ".len..], " ");
                if (tok.len <= key_buf.len) {
                    @memcpy(key_buf[0..tok.len], tok);
                    key_len = tok.len;
                }
            }
        } else if (std.ascii.eqlIgnoreCase(h.name, "mcp-protocol-version")) {
            mcp_headers.protocol_version = copyHeader(&version_buf, h.value);
        } else if (std.ascii.eqlIgnoreCase(h.name, "mcp-method")) {
            mcp_headers.method = copyHeader(&method_buf, h.value);
        } else if (std.ascii.eqlIgnoreCase(h.name, "mcp-name")) {
            mcp_headers.name = copyHeader(&name_buf, h.value);
        }
    }
    if (key_len == 0) {
        return request.respond(
            "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32600,\"message\":\"Missing Authorization: Bearer <sync-key>\"}}",
            .{ .status = .unauthorized, .extra_headers = &json_headers },
        );
    }
    const key = key_buf[0..key_len];

    var body_buf: [16 * 1024]u8 = undefined;
    const reader = request.readerExpectContinue(&body_buf) catch
        return request.respond("bad request", .{ .status = .bad_request });
    const body = reader.allocRemaining(gpa, .limited(MAX_BODY)) catch
        return request.respond("body too large", .{ .status = .payload_too_large });
    defer gpa.free(body);

    const rpc = mcp.handleRpc(gpa, ctx.store, key, body, mcp_headers) catch
        return request.respond("{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32603,\"message\":\"Internal error\"}}", .{ .status = .internal_server_error, .extra_headers = &json_headers });
    defer gpa.free(rpc.body);
    defer if (rpc.broadcast) |b| gpa.free(b);

    // A write tool fanned out changes — push them to this key's WS listeners.
    if (rpc.broadcast) |b| ctx.registry.broadcast(key, b, null);

    return request.respond(rpc.body, .{ .status = rpc.status, .extra_headers = &json_headers });
}

// --- Web Push (port of the Worker's /push routes + PushSubs DO) ---

/// SHA-256 hex of the `Authorization: Bearer <sync-key>`. Must run before the
/// body is read — header strings don't survive the body reader.
fn bearerHash(request: *Server.Request) ?[64]u8 {
    var it = request.iterateHeaders();
    while (it.next()) |h| {
        if (std.ascii.eqlIgnoreCase(h.name, "authorization") and std.ascii.startsWithIgnoreCase(h.value, "bearer ")) {
            const tok = std.mem.trim(u8, h.value["bearer ".len..], " ");
            if (tok.len > 0) return webpush.hashSyncKey(tok);
        }
    }
    return null;
}

fn readJsonBody(ctx: *Context, request: *Server.Request) ?std.json.Parsed(std.json.Value) {
    const gpa = ctx.registry.gpa;
    var body_buf: [16 * 1024]u8 = undefined;
    const reader = request.readerExpectContinue(&body_buf) catch return null;
    const body = reader.allocRemaining(gpa, .limited(64 * 1024)) catch return null;
    defer gpa.free(body);
    return std.json.parseFromSlice(std.json.Value, gpa, body, .{ .allocate = .alloc_always }) catch null;
}

const missing_auth = "{\"error\":\"Missing Authorization\"}";
const ok_json = "{\"ok\":true}";

fn handlePushSubscribe(ctx: *Context, request: *Server.Request) !void {
    const hash = bearerHash(request) orelse return request.respond(missing_auth, .{ .status = .unauthorized, .extra_headers = &json_headers });
    const parsed = readJsonBody(ctx, request) orelse
        return request.respond("{\"error\":\"Invalid subscription\"}", .{ .status = .bad_request, .extra_headers = &json_headers });
    defer parsed.deinit();

    // {"subscription":{"endpoint":"…","keys":{"p256dh":"…","auth":"…"}}}
    const sub = jsonPath(parsed.value, &.{"subscription"});
    const endpoint = jsonStr(jsonPath(sub, &.{"endpoint"}));
    const p256dh = jsonStr(jsonPath(sub, &.{ "keys", "p256dh" }));
    const auth = jsonStr(jsonPath(sub, &.{ "keys", "auth" }));
    if (endpoint == null or p256dh == null or auth == null or !std.mem.startsWith(u8, endpoint.?, "https://"))
        return request.respond("{\"error\":\"Invalid subscription\"}", .{ .status = .bad_request, .extra_headers = &json_headers });

    const now_ms = std.Io.Clock.now(.real, ctx.io).toMilliseconds();
    ctx.store.pushSubscribe(&hash, endpoint.?, p256dh.?, auth.?, now_ms) catch
        return request.respond("{\"error\":\"store failed\"}", .{ .status = .internal_server_error, .extra_headers = &json_headers });
    logHash("push subscribe", &hash, 0);
    return request.respond(ok_json, .{ .status = .ok, .extra_headers = &json_headers });
}

fn handlePushUnsubscribe(ctx: *Context, request: *Server.Request) !void {
    const hash = bearerHash(request) orelse return request.respond(missing_auth, .{ .status = .unauthorized, .extra_headers = &json_headers });
    ctx.store.pushUnsubscribe(&hash) catch {};
    logHash("push unsubscribe", &hash, 0);
    return request.respond(ok_json, .{ .status = .ok, .extra_headers = &json_headers });
}

fn handlePushHeartbeat(ctx: *Context, request: *Server.Request) !void {
    const hash = bearerHash(request) orelse return request.respond(missing_auth, .{ .status = .unauthorized, .extra_headers = &json_headers });
    const now_ms = std.Io.Clock.now(.real, ctx.io).toMilliseconds();
    // {"ts": <ms>} — falls back to now, like the Worker.
    var ts: i64 = now_ms;
    if (readJsonBody(ctx, request)) |parsed| {
        defer parsed.deinit();
        if (jsonPath(parsed.value, &.{"ts"})) |v| switch (v) {
            .integer => |i| if (i > 0) {
                ts = i;
            },
            .float => |f| if (f > 0) {
                ts = @intFromFloat(f);
            },
            else => {},
        };
    }
    ctx.store.pushHeartbeat(&hash, ts) catch {};
    return request.respond(ok_json, .{ .status = .ok, .extra_headers = &json_headers });
}

fn jsonPath(root: ?std.json.Value, keys: []const []const u8) ?std.json.Value {
    var v = root orelse return null;
    for (keys) |k| {
        if (v != .object) return null;
        v = v.object.get(k) orelse return null;
    }
    return v;
}

fn jsonStr(v: ?std.json.Value) ?[]const u8 {
    return switch (v orelse return null) {
        .string => |s| if (s.len > 0) s else null,
        else => null,
    };
}

fn handlePull(ctx: *Context, request: *Server.Request, key: []const u8, target: []const u8) !void {
    const gpa = ctx.registry.gpa;
    const since = sinceOf(target);
    var out: std.ArrayList(u8) = .empty;
    defer out.deinit(gpa);
    ctx.store.rowsSinceJson(gpa, key, since, &out) catch
        return request.respond("{\"error\":\"query failed\"}", .{ .status = .internal_server_error, .extra_headers = &json_headers });
    logReq("pull", key, since);
    return request.respond(out.items, .{ .status = .ok, .extra_headers = &json_headers });
}

// --- WebSocket ---

fn handleWebSocket(ctx: *Context, request: *Server.Request, sec_key: []const u8, key_path: []const u8) void {
    var ws = request.respondWebSocket(.{ .key = sec_key }) catch return;
    ws.flush() catch return;

    // Own copy of the sync key (the request target buffer is not guaranteed to
    // survive the connection).
    var key_buf: [128]u8 = undefined;
    if (key_path.len > key_buf.len) return;
    @memcpy(key_buf[0..key_path.len], key_path);
    const key = key_buf[0..key_path.len];

    var conn = Conn{ .ws = &ws, .key = key };
    ctx.registry.register(&conn) catch return;
    logReq("ws connect", key, 0);
    defer {
        ctx.registry.unregister(&conn);
        logReq("ws disconnect", key, 0);
    }

    while (true) {
        const msg = ws.readSmallMessage() catch return; // ConnectionClose / error → done
        switch (msg.opcode) {
            .ping => conn.sendOp(msg.data, .pong),
            .pong => {},
            .text => handleWsText(ctx, &conn, key, msg.data),
            else => {}, // ignore binary / continuation
        }
    }
}

fn handleWsText(ctx: *Context, conn: *Conn, key: []const u8, text: []const u8) void {
    const gpa = ctx.registry.gpa;
    const parsed = std.json.parseFromSlice(std.json.Value, gpa, text, .{}) catch return;
    defer parsed.deinit();
    if (parsed.value != .object) return;
    const obj = parsed.value.object;
    const msg_type = (obj.get("type") orelse return);
    if (msg_type != .string) return;
    const t = msg_type.string;

    if (std.mem.eql(u8, t, "push")) {
        var push = protocol.parsePush(gpa, text) catch return;
        defer push.deinit();
        const merged = ctx.store.merge(key, push.rows) catch return;
        // Exclude the sender; it already applied the change locally.
        broadcastChanges(ctx, gpa, key, push.rows, conn);
        var out: [64]u8 = undefined;
        const ack = std.fmt.bufPrint(&out, "{{\"type\":\"push_ack\",\"merged\":{d}}}", .{merged}) catch return;
        conn.send(ack);
    } else if (std.mem.eql(u8, t, "pull")) {
        const since: i64 = if (obj.get("since")) |v| switch (v) {
            .integer => |i| i,
            else => 0,
        } else 0;
        // rowsSinceJson writes `{"rows":[...]}`; splice in the type field by
        // dropping its leading '{'.
        var rows_json: std.ArrayList(u8) = .empty;
        defer rows_json.deinit(gpa);
        ctx.store.rowsSinceJson(gpa, key, since, &rows_json) catch return;
        if (rows_json.items.len == 0) return;
        var result: std.ArrayList(u8) = .empty;
        defer result.deinit(gpa);
        result.appendSlice(gpa, "{\"type\":\"pull_result\",") catch return;
        result.appendSlice(gpa, rows_json.items[1..]) catch return;
        conn.send(result.items);
    }
    // "pong" and unknown types: ignore.
}

/// Build `{"type":"changes","rows":[...]}` and broadcast it to `key`'s sockets.
fn broadcastChanges(ctx: *Context, gpa: std.mem.Allocator, key: []const u8, rows: []const store_mod.Row, exclude: ?*Conn) void {
    if (rows.len == 0) return;
    var payload: std.ArrayList(u8) = .empty;
    defer payload.deinit(gpa);
    payload.appendSlice(gpa, "{\"type\":\"changes\",\"rows\":") catch return;
    store_mod.appendRowsArrayJson(gpa, &payload, rows) catch return;
    payload.append(gpa, '}') catch return;
    ctx.registry.broadcast(key, payload.items, exclude);
}

/// One-line request log to stderr (the dev terminal). The sync key is a secret,
/// so only its first 8 chars are shown — enough to correlate, not to leak.
/// One-line request log to journald. The sync key is the user's only secret,
/// so not even a prefix of it is logged — only the first 8 hex chars of its
/// SHA-256 (the same id the push routes store), enough to correlate lines.
fn logReq(tag: []const u8, key: []const u8, n: i64) void {
    logHash(tag, &webpush.hashSyncKey(key), n);
}

fn logHash(tag: []const u8, hash: *const [64]u8, n: i64) void {
    std.debug.print("[taijobi-sync] {s} key#{s} n={d}\n", .{ tag, hash[0..8], n });
}

/// Copy a header value into `buf`; empty when it doesn't fit (treated as missing).
fn copyHeader(buf: []u8, value: []const u8) []const u8 {
    if (value.len > buf.len) return "";
    @memcpy(buf[0..value.len], value);
    return buf[0..value.len];
}

/// Path portion of a request target (everything before `?`).
fn pathOf(target: []const u8) []const u8 {
    const q = std.mem.indexOfScalar(u8, target, '?') orelse return target;
    return target[0..q];
}

/// Parse the `since` query parameter (defaults to 0).
fn sinceOf(target: []const u8) i64 {
    const q = std.mem.indexOfScalar(u8, target, '?') orelse return 0;
    var it = std.mem.splitScalar(u8, target[q + 1 ..], '&');
    while (it.next()) |pair| {
        if (std.mem.startsWith(u8, pair, "since=")) {
            return std.fmt.parseInt(i64, pair["since=".len..], 10) catch 0;
        }
    }
    return 0;
}

test "pathOf and sinceOf" {
    try std.testing.expectEqualStrings("/sync/abc", pathOf("/sync/abc?since=100"));
    try std.testing.expectEqualStrings("/sync/abc", pathOf("/sync/abc"));
    try std.testing.expectEqual(@as(i64, 100), sinceOf("/sync/abc?since=100"));
    try std.testing.expectEqual(@as(i64, 0), sinceOf("/sync/abc"));
    try std.testing.expectEqual(@as(i64, 42), sinceOf("/sync/abc?foo=1&since=42"));
}
