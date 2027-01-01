const std = @import("std");
const builtin = @import("builtin");
const ndk = @import("src/ndk.zig");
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
    cargo_exe: []const u8,
) *std.Build.Step.Compile {
    const android_target = ndk.getAndroidTriple(target.result) catch {
        std.debug.panic("target must be Android", .{});
    };
    std.debug.assert(target.result.os.tag == .linux);
    const android_api_version: u32 = target.result.os.version_range.linux.android;

    const ndk_sysroot = b.pathJoin(&.{
        ndk_home,
        "toolchains",
        "llvm",
        "prebuilt",
        ndkPrebuiltTag(),
        "sysroot",
    });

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
    linkTinyasrArchive(b, lib, target.result, ndk_home, cargo_exe);

    b.installArtifact(lib);
    return lib;
}

fn rustTriple(target: std.Target) []const u8 {
    return switch (target.cpu.arch) {
        .aarch64 => "aarch64-linux-android",
        .arm => "armv7-linux-androideabi",
        .x86_64 => "x86_64-linux-android",
        else => std.debug.panic("no Rust target for {s}", .{@tagName(target.cpu.arch)}),
    };
}

/// tinyasr commit valet builds against. When bumping it, diff `include/tinyasr.h` and update
/// src/bridge/tinyasr.zig.
const TINYASR_URL = "https://github.com/dkaraush/tinyasr";
const TINYASR_REV = "c2e03f26442ab2e4b9e14c3919a85eede2f86d84";

/// Builds tinyasr's own staticlib with cargo and links it in. tinyasr has no C code, build
/// script or dependencies, so cargo needs no C compiler or linker for the Android target;
/// only the final link happens here.
fn linkTinyasrArchive(
    b: *std.Build,
    lib: *std.Build.Step.Compile,
    target: std.Target,
    ndk_home: []const u8,
    cargo_exe: []const u8,
) void {
    const rust_triple = rustTriple(target);
    const src_dir = std.Build.LazyPath.cache_root.path(b, "tinyasr-" ++ TINYASR_REV[0..12]);
    const target_dir = std.Build.LazyPath.cache_root.path(b, "cargo");

    // The repo commits ~1.4 GB of models at this rev; a blobless sparse checkout of the crate
    // alone is a few hundred KB. Skipped once the checkout exists.
    const fetch = b.addSystemCommand(&.{
        "sh", "-ec",
        \\[ -f "$0/Cargo.toml" ] && exit 0
        \\rm -rf "$0" && git init -q "$0" && cd "$0"
        \\git sparse-checkout set --no-cone /Cargo.toml /src/ /include/
        \\git fetch -q --depth 1 --filter=blob:none "$1" "$2"
        \\git checkout -q FETCH_HEAD
    });
    fetch.addDirectoryArg(src_dir);
    fetch.addArgs(&.{ TINYASR_URL, TINYASR_REV });
    fetch.has_side_effects = true;

    // `cargo rustc` builds only the staticlib (tinyasr also lists rlib), and the --config flags
    // give it fat LTO and a smaller archive than tinyasr's own release profile. The toolchain
    // comes from native/rust-toolchain.toml, which rustup finds above the cache dir.
    const cargo = b.addSystemCommand(&.{
        cargo_exe,                           "rustc",
        "--release",                         "--lib",
        "--crate-type",                      "staticlib",
        "--target",                          rust_triple,
        "--no-default-features",             "--features=std,c-api",
        "--config=profile.release.lto=true", "--config=profile.release.strip=\"debuginfo\"",
    });
    cargo.setCwd(src_dir);
    cargo.addPrefixedDirectoryArg("--target-dir=", target_dir);
    // cargo does its own change tracking; always let it decide.
    cargo.has_side_effects = true;
    cargo.step.dependOn(&fetch.step);

    lib.step.dependOn(&cargo.step);
    lib.root_module.addObjectFile(target_dir.path(b, b.fmt("{s}/release/libtinyasr.a", .{rust_triple})));
    // Rust's std references _Unwind_* even with panic=abort.
    lib.root_module.addObjectFile(.{ .cwd_relative = ndkUnwindArchive(b, ndk_home, target) });
    lib.root_module.linkSystemLibrary("dl", .{});
    lib.root_module.linkSystemLibrary("m", .{});
}

fn ndkUnwindArchive(b: *std.Build, ndk_home: []const u8, target: std.Target) []const u8 {
    const clang_dir = b.pathJoin(&.{ ndk_home, "toolchains", "llvm", "prebuilt", ndkPrebuiltTag(), "lib", "clang" });
    const io = b.graph.io;
    var dir = std.Io.Dir.cwd().openDir(io, clang_dir, .{ .iterate = true }) catch |err| {
        std.debug.panic("cannot open {s}: {s}", .{ clang_dir, @errorName(err) });
    };
    defer dir.close(io);
    var iter = dir.iterate();
    const version = while (iter.next(io) catch null) |entry| {
        if (entry.kind == .directory) break b.graph.dupeString(entry.name);
    } else std.debug.panic("no clang runtime in {s}", .{clang_dir});
    const arch = switch (target.cpu.arch) {
        .aarch64 => "aarch64",
        .arm => "arm",
        .x86_64 => "x86_64",
        else => unreachable,
    };
    return b.pathJoin(&.{ clang_dir, version, "lib", "linux", arch, "libunwind.a" });
}

pub fn build(b: *std.Build) void {
    const optimize = b.standardOptimizeOption(.{});
    const build_targets = resolveBuildTargets(b);
    const cargo_exe = b.option([]const u8, "cargo", "cargo executable (default: cargo on PATH)") orelse "cargo";
    const ndk_root = androidNdkRoot(b);

    const native_step = b.step("native", "Build native JNI library");
    const jni_step = b.step("jni", "Build native library and copy to jniLibs");

    if (ndk_root) |root| {
        const ndk_home = resolveNdkHome(b, root);

        for (build_targets) |target_query| {
            const resolved_target = b.resolveTargetQuery(target_query);
            const native_lib = buildNativeLibrary(b, resolved_target, optimize, ndk_home, cargo_exe);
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

    const fmt_check = b.addFmt(.{ .paths = &.{ b.path("src"), b.path("build.zig"), b.path("build.zig.zon") } });
    const fmt_step = b.step("fmt", "Format Zig files");
    fmt_step.dependOn(&fmt_check.step);
}
