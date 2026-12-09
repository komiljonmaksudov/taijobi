const std = @import("std");

// taijobi-mcp: the Mac's MCP server over stdio. Same linking as
// taijobi-sync-zig: libtaijobi as a static lib without sqlite3.c, one SQLite
// compiled into the exe (libtaijobi's db code references it even though the
// tools here never open a database).

const sqlite_dir = "../libtaijobi/vendor";

const sqlite_flags: []const []const u8 = &.{
    "-DSQLITE_OMIT_LOAD_EXTENSION=1",
    "-DSQLITE_THREADSAFE=0",
    "-DSQLITE_TEMP_STORE=2",
    "-DSQLITE_OMIT_DEPRECATED=1",
    "-DSQLITE_OMIT_SHARED_CACHE=1",
    "-DSQLITE_DQS=0",
    "-DSQLITE_DEFAULT_MEMSTATUS=0",
};

pub fn build(b: *std.Build) void {
    const target = b.standardTargetOptions(.{});
    const optimize = b.standardOptimizeOption(.{});

    const exe = b.addExecutable(.{
        .name = "taijobi-mcp",
        .root_module = b.createModule(.{
            .root_source_file = b.path("src/main.zig"),
            .target = target,
            .optimize = optimize,
        }),
    });
    addSqlite(b, exe);
    exe.root_module.linkLibrary(libtaijobi(b, target, optimize));
    nativeLibc(b, exe);
    b.installArtifact(exe);

    const run_cmd = b.addRunArtifact(exe);
    run_cmd.step.dependOn(b.getInstallStep());
    run_cmd.addPassthruArgs();
    b.step("run", "Run the MCP server").dependOn(&run_cmd.step);

    const test_step = b.step("test", "Run unit tests");
    const t = b.addTest(.{
        .root_module = b.createModule(.{
            .root_source_file = b.path("src/text.zig"),
            .target = target,
            .optimize = optimize,
        }),
    });
    test_step.dependOn(&b.addRunArtifact(t).step);
}

fn libtaijobi(b: *std.Build, target: std.Build.ResolvedTarget, optimize: std.builtin.OptimizeMode) *std.Build.Step.Compile {
    const opts = b.addOptions();
    opts.addOption(bool, "mcp", true);
    const lib = b.addLibrary(.{
        .name = "taijobi",
        .linkage = .static,
        .root_module = b.createModule(.{
            .root_source_file = b.path("../libtaijobi/src/root.zig"),
            .target = target,
            .optimize = optimize,
        }),
    });
    lib.root_module.addOptions("build_options", opts);
    nativeLibc(b, lib);
    return lib;
}

fn addSqlite(b: *std.Build, step: *std.Build.Step.Compile) void {
    step.root_module.addIncludePath(b.path(sqlite_dir));
    step.root_module.addCSourceFile(.{
        .file = b.path(sqlite_dir ++ "/sqlite3.c"),
        .flags = sqlite_flags,
    });
}

/// Wire up libc. macOS needs the SDK (via xcrun) for headers; elsewhere
/// `link_libc` is enough.
fn nativeLibc(b: *std.Build, step: *std.Build.Step.Compile) void {
    if (step.rootModuleTarget().os.tag.isDarwin()) {
        addAppleSdkPaths(b, step) catch @panic("Apple SDK not found — is Xcode installed?");
    } else {
        step.root_module.link_libc = true;
    }
}

/// Detect Apple SDK via xcrun and configure include/framework/library paths.
/// Copied from libtaijobi/build.zig (Ghostty pattern).
fn addAppleSdkPaths(b: *std.Build, step: *std.Build.Step.Compile) !void {
    const target_val = step.rootModuleTarget();
    const libc = try std.zig.LibCInstallation.findNative(
        b.allocator,
        b.graph.io,
        .{
            .target = &target_val,
            .environ_map = &b.graph.environ_map,
            .verbose = false,
        },
    );

    var stream: std.Io.Writer.Allocating = .init(b.allocator);
    defer stream.deinit();
    try libc.render(&stream.writer);

    const wf = b.addWriteFiles();
    const path = wf.add("libc.txt", stream.written());
    step.setLibCFile(path);

    if (libc.sys_include_dir) |sys_include| {
        const down1 = std.fs.path.dirname(sys_include).?;
        const down2 = std.fs.path.dirname(down1).?;
        const framework_path = try std.fs.path.join(b.allocator, &.{ down2, "System", "Library", "Frameworks" });
        const library_path = try std.fs.path.join(b.allocator, &.{ down1, "lib" });
        step.root_module.addSystemFrameworkPath(.{ .cwd_relative = framework_path });
        step.root_module.addSystemIncludePath(.{ .cwd_relative = sys_include });
        step.root_module.addLibraryPath(.{ .cwd_relative = library_path });
    }
}
