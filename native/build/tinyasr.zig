//! Build upstream's C API as a static archive. Zig owns the final Android link.
const Self = @This();
const std = @import("std");

cargo_exe: []const u8,

/// Register the tool override once, even when building several ABIs.
pub fn init(b: *std.Build) Self {
    return .{
        .cargo_exe = b.option([]const u8, "cargo", "cargo executable (default: cargo on PATH)") orelse "cargo",
    };
}

/// Compile only the staticlib, with fat LTO to keep the JNI library small.
pub fn link(self: Self, b: *std.Build, lib: *std.Build.Step.Compile, target: std.Target, toolchain: []const u8) void {
    const source = b.lazyDependency("tinyasr", .{}) orelse return;
    const triple = switch (target.cpu.arch) {
        .aarch64 => "aarch64-linux-android",
        .arm => "armv7-linux-androideabi",
        .x86_64 => "x86_64-linux-android",
        else => std.debug.panic("no Rust target for {s}", .{@tagName(target.cpu.arch)}),
    };
    const target_dir = std.Build.LazyPath.cache_root.path(b, "cargo");
    const cargo = b.addSystemCommand(&.{
        self.cargo_exe,                      "rustc",
        "--release",                         "--lib",
        "--crate-type",                      "staticlib",
        "--target",                          triple,
        "--no-default-features",             "--features=std,c-api",
        "--config=profile.release.lto=true", "--config=profile.release.strip=\"debuginfo\"",
        "--frozen",
    });
    // rustup discovers native/rust-toolchain.toml from the working directory.
    cargo.setCwd(b.path("."));
    cargo.addPrefixedFileArg("--manifest-path=", source.path("Cargo.toml"));
    cargo.addPrefixedDirectoryArg("--target-dir=", target_dir);
    // Let Cargo track Rust sources and toolchain changes.
    cargo.has_side_effects = true;
    lib.step.dependOn(&cargo.step);
    lib.root_module.addObjectFile(target_dir.path(b, b.fmt("{s}/release/libtinyasr.a", .{triple})));

    // Rust's std references _Unwind_* even with panic=abort.
    lib.root_module.addObjectFile(.{ .cwd_relative = unwindArchive(b, toolchain, target) });
    lib.root_module.linkSystemLibrary("dl", .{});
    lib.root_module.linkSystemLibrary("m", .{});
}

fn unwindArchive(b: *std.Build, toolchain: []const u8, target: std.Target) []const u8 {
    const clang_dir = b.pathJoin(&.{ toolchain, "lib", "clang" });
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
