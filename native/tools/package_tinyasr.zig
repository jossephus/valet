//! Packages one upstream tinyasr commit as the source archive `build.zig.zon` pins.
//!
//!   cd native && zig build package-tinyasr -- <full upstream commit SHA>
//!
//! It takes only what the Cargo build needs (manifest, license, readme, src/, include/), adds a
//! Cargo.lock so the build can run `cargo --frozen`, and writes `tinyasr-<sha12>.tar.gz` in the
//! current directory, then prints the Zig hash. Upload the archive as a GitHub prerelease asset
//! and update the URL, hash and SHA comment in build.zig.zon; don't commit the archive.
//!
//! Git fetches the source and Cargo writes the lockfile, so both must be on PATH. It runs from
//! native/ so rustup picks up native/rust-toolchain.toml. `zig fetch` hashes the unpacked files
//! (names, contents and executable bits), not the tarball's bytes, so writing the archive here
//! rather than with `tar` gives the same hash.

const std = @import("std");
const Io = std.Io;
const Allocator = std.mem.Allocator;
const flate = std.compress.flate;

const upstream = "https://github.com/dkaraush/tinyasr";

/// Everything `cargo rustc --features=std,c-api` reads; the rest of the repo (models, tests,
/// benchmarks) stays out so the archive is small.
const sparse_paths = [_][]const u8{ "/Cargo.toml", "/LICENSE", "/README.md", "/src/", "/include/" };
const archive_entries = [_][]const u8{ "Cargo.toml", "Cargo.lock", "LICENSE", "README.md", "src", "include" };

/// Inside native/.zig-cache, so a failed run leaves nothing outside the cache.
const work_dir = ".zig-cache/package-tinyasr";

pub fn main(init: std.process.Init) !void {
    const arena = init.arena.allocator();
    const io = init.io;
    const args = try init.minimal.args.toSlice(arena);
    if (args.len != 3 or !isFullSha(args[2])) {
        std.debug.print("usage: zig build package-tinyasr -- <full 40-character upstream commit SHA>\n", .{});
        std.process.exit(2);
    }
    const zig_exe = args[1];
    const rev = args[2];

    const cwd = Io.Dir.cwd();
    cwd.deleteTree(io, work_dir) catch {};
    defer cwd.deleteTree(io, work_dir) catch {};
    const src = try std.fs.path.join(arena, &.{ work_dir, "tinyasr" });
    try cwd.createDirPath(io, src);

    try checkout(arena, io, src, rev);
    const manifest = try std.fs.path.join(arena, &.{ src, "Cargo.toml" });
    // Offline: tinyasr's C API has no crates.io dependencies, and the lockfile must not depend
    // on whatever the registry index holds today.
    try exec(arena, io, &.{ "cargo", "generate-lockfile", "--offline", "--manifest-path", manifest }, .inherit);

    const archive = try std.fmt.allocPrint(arena, "tinyasr-{s}.tar.gz", .{rev[0..12]});
    var src_dir = try cwd.openDir(io, src, .{ .iterate = true });
    defer src_dir.close(io);
    try writeArchive(arena, io, src_dir, archive);
    std.debug.print("wrote {s}\n", .{archive});
    // Prints the hash for build.zig.zon and puts the package in the global cache.
    try exec(arena, io, &.{ zig_exe, "fetch", archive }, .inherit);
}

fn isFullSha(rev: []const u8) bool {
    if (rev.len != 40) return false;
    for (rev) |c| if (!std.ascii.isHex(c) or std.ascii.isUpper(c)) return false;
    return true;
}

/// A shallow, sparse checkout of exactly `rev`, with only the files the archive needs.
fn checkout(arena: Allocator, io: Io, src: []const u8, rev: []const u8) !void {
    const at: std.process.Child.Cwd = .{ .path = src };
    try exec(arena, io, &.{ "git", "init", "-q" }, at);
    try exec(arena, io, &(.{ "git", "sparse-checkout", "set", "--no-cone" } ++ sparse_paths), at);
    try exec(arena, io, &.{ "git", "fetch", "-q", "--depth", "1", "--filter=blob:none", upstream, rev }, at);
    try exec(arena, io, &.{ "git", "checkout", "-q", "FETCH_HEAD" }, at);
    // A short or mistyped SHA could fetch some other commit; the pin must be the one asked for.
    const head = try output(arena, io, &.{ "git", "rev-parse", "HEAD" }, at);
    if (!std.mem.eql(u8, std.mem.trimEnd(u8, head, "\n"), rev)) {
        std.debug.print("checked out {s}, expected {s}\n", .{ head, rev });
        return error.WrongCommit;
    }
}

fn exec(arena: Allocator, io: Io, argv: []const []const u8, cwd: std.process.Child.Cwd) !void {
    var child = std.process.spawn(io, .{ .argv = argv, .cwd = cwd }) catch |err| switch (err) {
        error.FileNotFound => {
            // cargo comes from rustup in the Nix dev shell (`nix develop`), not from the system.
            std.debug.print("{s} not found on PATH\n", .{argv[0]});
            return error.CommandFailed;
        },
        else => |e| return e,
    };
    const term = try child.wait(io);
    if (!term.success()) return commandFailed(arena, argv, term);
}

fn output(arena: Allocator, io: Io, argv: []const []const u8, cwd: std.process.Child.Cwd) ![]const u8 {
    const result = try std.process.run(arena, io, .{ .argv = argv, .cwd = cwd });
    if (!result.term.success()) {
        std.debug.print("{s}", .{result.stderr});
        return commandFailed(arena, argv, result.term);
    }
    return result.stdout;
}

fn commandFailed(arena: Allocator, argv: []const []const u8, term: std.process.Child.Term) error{CommandFailed} {
    const command = std.mem.join(arena, " ", argv) catch argv[0];
    std.debug.print("`{s}` failed: {any}\n", .{ command, term });
    return error.CommandFailed;
}

/// Writes `archive_entries` at the archive root, the layout both `zig fetch` and the Cargo build
/// expect. Entries are sorted and mtimes zeroed so the archive itself is stable too.
fn writeArchive(arena: Allocator, io: Io, src: Io.Dir, path: []const u8) !void {
    var files: std.ArrayList([]const u8) = .empty;
    for (archive_entries) |entry| try collect(arena, io, src, entry, &files);
    std.mem.sortUnstable([]const u8, files.items, {}, struct {
        fn lessThan(_: void, a: []const u8, b: []const u8) bool {
            return std.mem.lessThan(u8, a, b);
        }
    }.lessThan);

    var file = try Io.Dir.cwd().createFile(io, path, .{});
    defer file.close(io);
    var file_buffer: [64 * 1024]u8 = undefined;
    var file_writer = file.writer(io, &file_buffer);
    var window: [flate.max_window_len]u8 = undefined;
    var gzip = try flate.Compress.init(&file_writer.interface, &window, .gzip, .level_9);
    var tar: std.tar.Writer = .{ .underlying_writer = &gzip.writer };
    for (files.items) |name| {
        const contents = try src.readFileAlloc(io, name, arena, .unlimited);
        const stat = try src.statFile(io, name, .{});
        try tar.writeFileBytes(name, contents, .{ .mode = archiveMode(stat.permissions.toMode()) });
    }
    try tar.finishPedantically();
    try gzip.finish();
    try file_writer.interface.flush();
}

/// Regular files under `entry` (or `entry` itself), as `/`-separated paths relative to `src`.
fn collect(arena: Allocator, io: Io, src: Io.Dir, entry: []const u8, files: *std.ArrayList([]const u8)) !void {
    const stat = try src.statFile(io, entry, .{});
    if (stat.kind != .directory) return files.append(arena, try arena.dupe(u8, entry));
    var dir = try src.openDir(io, entry, .{ .iterate = true });
    defer dir.close(io);
    var walker = try dir.walk(arena);
    defer walker.deinit();
    while (try walker.next(io)) |item| {
        if (item.kind != .file) continue;
        const relative = try std.mem.replaceOwned(u8, arena, item.path, std.fs.path.sep_str, "/");
        try files.append(arena, try std.fmt.allocPrint(arena, "{s}/{s}", .{ entry, relative }));
    }
}

/// Only the executable bit reaches the package hash; normalise the rest so umask doesn't matter.
fn archiveMode(mode: std.posix.mode_t) u32 {
    return if (mode & 0o111 != 0) 0o755 else 0o644;
}

test "only full lowercase commit SHAs are accepted" {
    try std.testing.expect(isFullSha("c2e03f26442ab2e4b9e14c3919a85eede2f86d84"));
    try std.testing.expect(!isFullSha("c2e03f26442a"));
    try std.testing.expect(!isFullSha("C2E03F26442AB2E4B9E14C3919A85EEDE2F86D84"));
    try std.testing.expect(!isFullSha("g2e03f26442ab2e4b9e14c3919a85eede2f86d84"));
}

test "archive modes keep only the executable bit" {
    try std.testing.expectEqual(@as(u32, 0o644), archiveMode(0o664));
    try std.testing.expectEqual(@as(u32, 0o755), archiveMode(0o775));
}
