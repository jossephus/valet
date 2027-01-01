//! Android JNI library and packaging for Valet.
const std = @import("std");
const builtin = @import("builtin");
const ndk = @import("src/ndk.zig");
const TinyAsr = @import("build/tinyasr.zig");
const Translator = @import("translate_c").Translator;

/// Valet ships arm64-v8a only; API 26 matches the app's minSdk.
const default_build_targets: []const std.Target.Query = &.{
    .{ .cpu_arch = .aarch64, .os_tag = .linux, .abi = .android, .android_api_level = 26 },
};

fn resolveBuildTargets(b: *std.Build) []const std.Target.Query {
    const maybe_target = b.option(
        []const u8,
        "target",
        "Android target triple (default: aarch64-linux-android.26)",
    ) orelse return default_build_targets;

    var query = std.Target.Query.parse(.{ .arch_os_abi = maybe_target }) catch |err| {
        std.debug.panic("invalid -Dtarget '{s}': {s}", .{ maybe_target, @errorName(err) });
    };
    if (query.android_api_level == null) query.android_api_level = 26;

    const targets = b.allocator.alloc(std.Target.Query, 1) catch @panic("OOM");
    targets[0] = query;
    return targets;
}

fn ndkPrebuiltTag() []const u8 {
    const os_part = switch (builtin.target.os.tag) {
        .macos => "darwin",
        .linux => "linux",
        .windows => "windows",
        else => @panic("Unsupported host OS for Android NDK prebuilt toolchain"),
    };

    // NDK only provides x86_64 prebuilt tools for macOS (works on Apple Silicon via Rosetta 2)
    const arch_part = switch (builtin.target.cpu.arch) {
        .x86_64 => "x86_64",
        .aarch64 => if (builtin.target.os.tag == .macos) "x86_64" else "aarch64",
        else => @panic("Unsupported host architecture for Android NDK prebuilt toolchain"),
    };

    return std.fmt.comptimePrint("{s}-{s}", .{ os_part, arch_part });
}

fn androidNdkRoot(b: *std.Build) ?[]const u8 {
    const option = b.option([]const u8, "android-ndk", "Android NDK root (default: $ANDROID_NDK_HOME, then $ANDROID_NDK_ROOT)");
    if (option) |path| {
        if (path.len > 0) return path;
    }
    b.graph.poisonCache();
    const env = &b.graph.environ_map;
    return env.get("ANDROID_NDK_HOME") orelse env.get("ANDROID_NDK_ROOT");
}

fn resolveNdkHome(b: *std.Build, ndk_root: []const u8) []const u8 {
    b.dependOnDirectoryContents(.{ .cwd_relative = ndk_root });
    const io = b.graph.io;
    const cwd = std.Io.Dir.cwd();

    const toolchains_path = b.pathJoin(&.{ ndk_root, "toolchains", "llvm" });
    cwd.access(io, toolchains_path, .{}) catch {
        // $ANDROID_NDK_ROOT may point at the `ndk/` directory holding versioned NDKs.
        var dir = cwd.openDir(io, ndk_root, .{ .iterate = true }) catch return ndk_root;
        defer dir.close(io);

        var iter = dir.iterate();
        while (iter.next(io) catch null) |entry| {
            if (entry.kind != .directory) continue;
            return b.pathJoin(&.{ ndk_root, entry.name });
        }
        return ndk_root;
    };

    return ndk_root;
}

/// Translates jni.h and android/log.h (tinyasr is declared in tinyasr.zig).
/// `@cImport` is gone in Zig 0.17. Like chuchu, this uses the translate_c
/// package because it takes a libc file: with the NDK sysroot as the libc, the
/// host's own headers (glibc on Linux CI) never enter the search path.
fn translateBridgeHeaders(
    b: *std.Build,
    target: std.Build.ResolvedTarget,
    optimize: std.lang.Optimize,
    libc_file: std.Build.LazyPath,
) *std.Build.Module {
    const translator: Translator = .init(b.dependency("translate_c", .{}), .{
        .c_source_file = b.path("src/bridge/c.h"),
        .target = target,
        .optimize = if (optimize == .safe) .fast else optimize,
        .libc_file = libc_file,
    });
    translator.mod.optimize = optimize;
    return translator.mod;
}

fn buildNativeLibrary(
    b: *std.Build,
    target: std.Build.ResolvedTarget,
    optimize: std.lang.Optimize,
    ndk_home: []const u8,
    asr: TinyAsr,
) *std.Build.Step.Compile {
    const android_target = ndk.getAndroidTriple(target.result) catch {
        std.debug.panic("target must be Android", .{});
    };
    std.debug.assert(target.result.os.tag == .linux);
    const android_api_version: u32 = target.result.os.version_range.linux.android;

    const toolchain = b.pathJoin(&.{
        ndk_home,
        "toolchains",
        "llvm",
        "prebuilt",
        ndkPrebuiltTag(),
    });
    const ndk_sysroot = b.pathJoin(&.{ toolchain, "sysroot" });

    const libc_config = ndk.createLibC(
        b,
        android_target,
        android_api_version,
        ndk_sysroot,
    );

    const include_dir = b.pathJoin(&.{ ndk_sysroot, "usr", "include" });
    const target_include_dir = b.pathJoin(&.{ include_dir, android_target });

    const root_module = b.createModule(.{
        .root_source_file = b.path("src/bridge/valet_asr.zig"),
        .target = target,
        .optimize = optimize,
        .link_libc = true,
        .strip = true,
        .unwind_tables = .none,
        .omit_frame_pointer = true,
    });
    root_module.addImport("c", translateBridgeHeaders(b, target, optimize, libc_config));

    const lib = b.addLibrary(.{
        .linkage = .dynamic,
        .name = "valet_jni",
        .root_module = root_module,
    });
    lib.link_function_sections = true;
    lib.link_data_sections = true;
    lib.link_gc_sections = true;
    lib.link_eh_frame_hdr = false;
    lib.use_llvm = true;

    root_module.addIncludePath(.{ .cwd_relative = include_dir });
    root_module.addIncludePath(.{ .cwd_relative = target_include_dir });

    const api_dir = b.fmt("{d}", .{android_api_version});
    const lib_dir = b.pathJoin(&.{ ndk_sysroot, "usr", "lib", android_target, api_dir });
    root_module.addLibraryPath(.{ .cwd_relative = lib_dir });

    lib.setLibCFile(libc_config);
    root_module.linkSystemLibrary("log", .{});
    lib.version_script = b.path("src/bridge/version-script.map");
    asr.link(b, lib, target.result, toolchain);

    b.installArtifact(lib);
    return lib;
}

/// The Amharic word list builder runs on the host, not Android, and never needs the NDK. It is
/// always optimized: a debug build takes minutes over the 222 MB corpus.
fn addDictionarySteps(b: *std.Build, test_step: *std.Build.Step) void {
    const module = b.createModule(.{
        .root_source_file = b.path("tools/dictionary.zig"),
        .target = b.graph.host,
        .optimize = .fast,
    });
    const exe = b.addExecutable(.{ .name = "valet-dictionary", .root_module = module });
    const run = b.addRunArtifact(exe);
    run.addPassthruArgs();
    b.step("dictionary", "Build the Amharic word list: -- <afriberta amharic train.txt> <out.txt.gz>")
        .dependOn(&run.step);

    const tests = b.addTest(.{ .root_module = module });
    test_step.dependOn(&b.addRunArtifact(tests).step);
}

/// Maintainer-only: packages an upstream tinyasr commit for build.zig.zon (see the tool's docs).
/// Runs git and cargo, so it is never cached.
fn addTinyAsrPackageStep(b: *std.Build, test_step: *std.Build.Step) void {
    const module = b.createModule(.{
        .root_source_file = b.path("tools/package_tinyasr.zig"),
        .target = b.graph.host,
        .optimize = .debug,
    });
    const exe = b.addExecutable(.{ .name = "package-tinyasr", .root_module = module });
    const run = b.addRunArtifact(exe);
    // rustup finds native/rust-toolchain.toml from here, and the archive lands here.
    run.setCwd(b.path("."));
    run.addArg(b.graph.zig_exe);
    run.addPassthruArgs();
    run.has_side_effects = true;
    b.step("package-tinyasr", "Package a tinyasr commit for build.zig.zon: -- <full upstream SHA>")
        .dependOn(&run.step);

    const tests = b.addTest(.{ .root_module = module });
    test_step.dependOn(&b.addRunArtifact(tests).step);
}

pub fn build(b: *std.Build) void {
    const optimize = b.standardOptimizeOption(.{});
    const build_targets = resolveBuildTargets(b);
    const asr = TinyAsr.init(b);
    const ndk_root = androidNdkRoot(b);

    const native_step = b.step("native", "Build native JNI library");
    const jni_step = b.step("jni", "Build native library and copy to jniLibs");

    if (ndk_root) |root| {
        const ndk_home = resolveNdkHome(b, root);

        for (build_targets) |target_query| {
            const resolved_target = b.resolveTargetQuery(target_query);
            const native_lib = buildNativeLibrary(b, resolved_target, optimize, ndk_home, asr);
            native_step.dependOn(&native_lib.step);

            const abi_name = ndk.getOutputDir(resolved_target.result) catch unreachable;
            const update_jni_libs = b.addUpdateSourceFiles();
            jni_step.dependOn(&update_jni_libs.step);
            update_jni_libs.addCopyFileToSource(
                native_lib.getEmittedBin(),
                b.fmt("../android/app/src/main/jniLibs/{s}/libvalet_jni.so", .{abi_name}),
            );
        }
    } else {
        native_step.dependOn(&b.addFail("Android NDK not found: pass -Dandroid-ndk or set $ANDROID_NDK_HOME").step);
        jni_step.dependOn(native_step);
    }

    const test_step = b.step("test", "Run host-side tool tests");
    addDictionarySteps(b, test_step);
    addTinyAsrPackageStep(b, test_step);

    const fmt_check = b.addFmt(.{ .paths = &.{ b.path("src"), b.path("build"), b.path("tools"), b.path("build.zig"), b.path("build.zig.zon") } });
    const fmt_step = b.step("fmt", "Format Zig files");
    fmt_step.dependOn(&fmt_check.step);
}
