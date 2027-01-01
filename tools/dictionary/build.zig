//! Builds the word list tool: `zig build run -Doptimize=ReleaseFast -- <train.txt> <out.txt.gz>`.
const std = @import("std");

pub fn build(b: *std.Build) void {
    const target = b.standardTargetOptions(.{});
    const optimize = b.standardOptimizeOption(.{});
    const module = b.createModule(.{
        .root_source_file = b.path("dictionary.zig"),
        .target = target,
        .optimize = optimize,
    });

    const exe = b.addExecutable(.{ .name = "valet-dictionary", .root_module = module });
    b.installArtifact(exe);

    const run = b.addRunArtifact(exe);
    run.addPassthruArgs();
    b.step("run", "Build the word list: -- <afriberta amharic train.txt> <out.txt.gz>").dependOn(&run.step);

    const tests = b.addTest(.{ .root_module = module });
    b.step("test", "Run the tool's tests").dependOn(&b.addRunArtifact(tests).step);
}
