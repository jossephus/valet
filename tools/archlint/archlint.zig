//! Checks the Android app's package dependencies against its layering: leaf packages import
//! nothing from the app, feature packages import only the leaves they need (never each other),
//! the keyboard UI imports only settings and the theme, and no packages form a cycle.
//!
//! It reads `package` and `import` lines, so it sees what Kotlin sees at the file level: code in
//! the same package needs no import and is never an edge. Root-package files (MainActivity,
//! TextSink) are separate nodes, because the root package holds both an entry point and a leaf.
//!
//!   zig run tools/archlint/archlint.zig -- android/app/src/main/java/com/jossephus/valet
//!   zig test tools/archlint/archlint.zig

const std = @import("std");
const Io = std.Io;
const Allocator = std.mem.Allocator;
const mem = std.mem;

const app_package = "com.jossephus.valet";

/// Prefix for root-package nodes, which are named after the file (or generated class) they are.
const root_prefix = "root:";

/// A package (and its subpackages) and the nodes it may import besides itself. Packages without a
/// rule are composition roots: they may import anything, but still can't form a cycle.
const Rule = struct {
    node: []const u8,
    allowed: []const []const u8,
};

const rules = [_]Rule{
    // Leaves.
    .{ .node = "download", .allowed = &.{} },
    .{ .node = "settings", .allowed = &.{} },
    .{ .node = "root:TextSink", .allowed = &.{} },
    .{ .node = "ui.theme", .allowed = &.{} },
    // Features: no imports between them.
    .{ .node = "clipboard", .allowed = &.{} },
    .{ .node = "typing", .allowed = &.{ "settings", "root:TextSink" } },
    .{ .node = "words", .allowed = &.{ "download", "root:TextSink" } },
    .{ .node = "service.asr", .allowed = &.{"download"} },
    // Keyboard UI: plain data in, actions out. `root:R` is the generated resource class.
    .{ .node = "ui.keyboard", .allowed = &.{ "settings", "ui.theme", "root:R" } },
};

/// One parsed Kotlin file.
const Source = struct {
    path: []const u8,
    /// Package relative to `app_package`; empty for the root package.
    package: []const u8,
    /// Imports inside the app, relative to `app_package`, in file order.
    imports: []const []const u8,
    /// Names declared at the top level (only used for root-package files).
    declarations: []const []const u8,
};

const Edge = struct {
    from: []const u8,
    to: []const u8,
    path: []const u8,
    import: []const u8,
};

pub fn main(init: std.process.Init) !void {
    const arena = init.arena.allocator();
    const io = init.io;
    const args = try init.minimal.args.toSlice(arena);
    if (args.len != 2) {
        std.debug.print("usage: {s} <kotlin source root of {s}>\n", .{ args[0], app_package });
        std.process.exit(2);
    }

    const sources = try readSources(arena, io, args[1]);
    var problems: std.ArrayList([]const u8) = .empty;
    try check(arena, sources, &problems);

    for (problems.items) |problem| std.debug.print("archlint: {s}\n", .{problem});
    if (problems.items.len > 0) {
        std.debug.print("archlint: {d} problem(s) in {d} files\n", .{ problems.items.len, sources.len });
        std.process.exit(1);
    }
    std.debug.print("archlint: {d} files ok\n", .{sources.len});
}

fn readSources(arena: Allocator, io: Io, root: []const u8) ![]const Source {
    var dir = try Io.Dir.cwd().openDir(io, root, .{ .iterate = true });
    defer dir.close(io);
    var walker = try dir.walk(arena);
    defer walker.deinit();

    var sources: std.ArrayList(Source) = .empty;
    while (try walker.next(io)) |entry| {
        if (entry.kind != .file or !mem.endsWith(u8, entry.basename, ".kt")) continue;
        const text = try entry.dir.readFileAlloc(io, entry.basename, arena, .limited(1 << 20));
        const path = try std.fs.path.join(arena, &.{ root, entry.path });
        if (try parseSource(arena, path, text)) |source| try sources.append(arena, source);
    }
    return sources.items;
}

/// Returns null for files outside `app_package` (none are expected, but they aren't ours to judge).
fn parseSource(arena: Allocator, path: []const u8, text: []const u8) !?Source {
    var package: ?[]const u8 = null;
    var imports: std.ArrayList([]const u8) = .empty;
    var declarations: std.ArrayList([]const u8) = .empty;

    var lines = mem.splitScalar(u8, text, '\n');
    while (lines.next()) |raw| {
        const line = mem.trimEnd(u8, raw, " \t\r;");
        if (mem.startsWith(u8, line, "package ")) {
            const name = mem.trim(u8, line["package ".len..], " ");
            package = relative(name) orelse return null;
        } else if (mem.startsWith(u8, line, "import ")) {
            var name = mem.trim(u8, line["import ".len..], " ");
            // `import a.B as C` still depends on a.B.
            if (mem.find(u8, name, " as ")) |alias| name = name[0..alias];
            if (relative(name)) |rel| {
                if (rel.len > 0) try imports.append(arena, rel);
            }
        } else if (topLevelName(line)) |name| {
            try declarations.append(arena, name);
        }
    }
    return .{
        .path = path,
        .package = package orelse "",
        .imports = imports.items,
        .declarations = declarations.items,
    };
}

/// `com.jossephus.valet.words` → `words`, the app package itself → empty, anything else → null.
fn relative(name: []const u8) ?[]const u8 {
    if (mem.eql(u8, name, app_package)) return "";
    if (!mem.startsWith(u8, name, app_package ++ ".")) return null;
    return name[app_package.len + 1 ..];
}

/// The name a top-level declaration introduces: `internal const val MAX_WORD = 32` → `MAX_WORD`.
/// Indented lines are members, not top-level declarations.
fn topLevelName(line: []const u8) ?[]const u8 {
    if (line.len == 0 or line[0] == ' ' or line[0] == '\t') return null;
    const keywords = [_][]const u8{ "class", "interface", "object", "fun", "val", "var", "typealias" };
    var tokens = mem.tokenizeScalar(u8, line, ' ');
    while (tokens.next()) |token| {
        for (keywords) |keyword| {
            if (!mem.eql(u8, token, keyword)) continue;
            var name = tokens.next() orelse return null;
            if (mem.findAny(u8, name, "(<:={")) |end| name = name[0..end];
            // Extension functions: `fun TextSink.accept(` declares `accept`.
            if (mem.findScalarLast(u8, name, '.')) |dot| name = name[dot + 1 ..];
            return if (name.len > 0) name else null;
        }
    }
    return null;
}

fn check(arena: Allocator, sources: []const Source, problems: *std.ArrayList([]const u8)) !void {
    var packages: std.StringArrayHashMapUnmanaged(void) = .empty;
    var root_symbols: std.StringArrayHashMapUnmanaged([]const u8) = .empty;
    for (sources) |source| {
        try packages.put(arena, source.package, {});
        if (source.package.len != 0) continue;
        const node = try rootNode(arena, source.path);
        for (source.declarations) |name| try root_symbols.put(arena, name, node);
    }

    var edges: std.ArrayList(Edge) = .empty;
    for (sources) |source| {
        const from = if (source.package.len == 0) try rootNode(arena, source.path) else source.package;
        for (source.imports) |import| {
            const to = try resolve(arena, import, packages, root_symbols);
            if (mem.eql(u8, from, to)) continue;
            try edges.append(arena, .{ .from = from, .to = to, .path = source.path, .import = import });
        }
    }

    for (edges.items) |edge| {
        const rule = ruleFor(edge.from) orelse continue;
        if (sameComponent(rule.node, edge.to)) continue;
        if (allows(rule, edge.to)) continue;
        try problems.append(arena, try std.fmt.allocPrint(
            arena,
            "{s}: imports {s}.{s}, but {s} may only import {s}",
            .{ edge.path, app_package, edge.import, rule.node, try allowedList(arena, rule) },
        ));
    }

    if (try findCycle(arena, edges.items)) |cycle| {
        try problems.append(arena, try std.fmt.allocPrint(
            arena,
            "package cycle: {s}",
            .{try mem.join(arena, " -> ", cycle)},
        ));
    }
}

fn rootNode(arena: Allocator, path: []const u8) ![]const u8 {
    const stem = std.fs.path.stem(path);
    return std.fmt.allocPrint(arena, root_prefix ++ "{s}", .{stem});
}

/// The node an import points at: the longest known package it is inside, or else the root file
/// that declares its first name (`root:R` for generated classes no file declares).
fn resolve(
    arena: Allocator,
    import: []const u8,
    packages: std.StringArrayHashMapUnmanaged(void),
    root_symbols: std.StringArrayHashMapUnmanaged([]const u8),
) ![]const u8 {
    var best: ?[]const u8 = null;
    for (packages.keys()) |package| {
        if (package.len == 0) continue;
        if (!mem.startsWith(u8, import, package) or import.len <= package.len) continue;
        if (import[package.len] != '.') continue;
        if (best == null or package.len > best.?.len) best = package;
    }
    if (best) |package| return package;

    const first = import[0 .. mem.findScalar(u8, import, '.') orelse import.len];
    if (root_symbols.get(first)) |node| return node;
    return std.fmt.allocPrint(arena, root_prefix ++ "{s}", .{first});
}

fn ruleFor(node: []const u8) ?Rule {
    for (rules) |rule| {
        if (sameComponent(rule.node, node)) return rule;
    }
    return null;
}

/// `words` covers `words` and `words.anything`; root nodes only cover themselves.
fn sameComponent(component: []const u8, node: []const u8) bool {
    if (mem.eql(u8, component, node)) return true;
    if (mem.startsWith(u8, component, root_prefix)) return false;
    return mem.startsWith(u8, node, component) and node.len > component.len and
        node[component.len] == '.';
}

fn allows(rule: Rule, node: []const u8) bool {
    for (rule.allowed) |allowed| {
        if (sameComponent(allowed, node)) return true;
    }
    return false;
}

fn allowedList(arena: Allocator, rule: Rule) ![]const u8 {
    if (rule.allowed.len == 0) return "nothing from the app";
    return mem.join(arena, ", ", rule.allowed);
}

/// Depth-first search for a back edge; returns the nodes of the first cycle found, closed (the
/// first node repeats at the end), or null.
fn findCycle(arena: Allocator, edges: []const Edge) !?[]const []const u8 {
    const State = enum { visiting, done };
    var state: std.StringArrayHashMapUnmanaged(State) = .empty;
    var stack: std.ArrayList([]const u8) = .empty;

    const Search = struct {
        fn visit(
            a: Allocator,
            all: []const Edge,
            node: []const u8,
            states: *std.StringArrayHashMapUnmanaged(State),
            path: *std.ArrayList([]const u8),
        ) !?[]const []const u8 {
            try states.put(a, node, .visiting);
            try path.append(a, node);
            for (all) |edge| {
                if (!mem.eql(u8, edge.from, node)) continue;
                if (states.get(edge.to)) |seen| {
                    if (seen == .done) continue;
                    // Back edge: the cycle is the path from edge.to to here.
                    var start: usize = 0;
                    for (path.items, 0..) |item, i| {
                        if (mem.eql(u8, item, edge.to)) start = i;
                    }
                    var cycle: std.ArrayList([]const u8) = .empty;
                    try cycle.appendSlice(a, path.items[start..]);
                    try cycle.append(a, edge.to);
                    return cycle.items;
                }
                if (try visit(a, all, edge.to, states, path)) |cycle| return cycle;
            }
            _ = path.pop();
            try states.put(a, node, .done);
            return null;
        }
    };

    for (edges) |edge| {
        if (state.contains(edge.from)) continue;
        if (try Search.visit(arena, edges, edge.from, &state, &stack)) |cycle| return cycle;
    }
    return null;
}

// ---- Tests ----

fn checkSources(arena: Allocator, files: []const [2][]const u8) ![]const []const u8 {
    var sources: std.ArrayList(Source) = .empty;
    for (files) |file| {
        if (try parseSource(arena, file[0], file[1])) |source| try sources.append(arena, source);
    }
    var problems: std.ArrayList([]const u8) = .empty;
    try check(arena, sources.items, &problems);
    return problems.items;
}

test "parses package, imports and top-level declarations" {
    var arena_state: std.heap.ArenaAllocator = .init(std.testing.allocator);
    defer arena_state.deinit();
    const source = (try parseSource(arena_state.allocator(), "TextSink.kt",
        \\package com.jossephus.valet
        \\
        \\import android.content.Context
        \\import com.jossephus.valet.words.Lexicon as Words
        \\
        \\interface TextSink {
        \\    fun commit(text: String)
        \\}
        \\
        \\internal const val MAX_WORD = 32
        \\internal fun TextSink.acceptSuggestion(word: String) {}
        \\
    )).?;
    try std.testing.expectEqualStrings("", source.package);
    try std.testing.expectEqual(1, source.imports.len);
    try std.testing.expectEqualStrings("words.Lexicon", source.imports[0]);
    try std.testing.expectEqual(3, source.declarations.len);
    try std.testing.expectEqualStrings("TextSink", source.declarations[0]);
    try std.testing.expectEqualStrings("MAX_WORD", source.declarations[1]);
    try std.testing.expectEqualStrings("acceptSuggestion", source.declarations[2]);
}

test "allowed imports pass" {
    var arena_state: std.heap.ArenaAllocator = .init(std.testing.allocator);
    defer arena_state.deinit();
    const problems = try checkSources(arena_state.allocator(), &.{
        .{ "TextSink.kt", "package com.jossephus.valet\ninterface TextSink\nconst val MAX_WORD = 32\n" },
        .{ "download/D.kt", "package com.jossephus.valet.download\nclass Downloader\n" },
        .{ "words/W.kt", "package com.jossephus.valet.words\nimport com.jossephus.valet.MAX_WORD\nimport com.jossephus.valet.download.Downloader\n" },
        .{ "ui/keyboard/K.kt", "package com.jossephus.valet.ui.keyboard\nimport com.jossephus.valet.R\n" },
        .{ "service/ime/S.kt", "package com.jossephus.valet.service.ime\nimport com.jossephus.valet.words.W\nimport com.jossephus.valet.ui.keyboard.K\n" },
    });
    try std.testing.expectEqual(0, problems.len);
}

test "imports between features are reported" {
    var arena_state: std.heap.ArenaAllocator = .init(std.testing.allocator);
    defer arena_state.deinit();
    const problems = try checkSources(arena_state.allocator(), &.{
        .{ "typing/T.kt", "package com.jossephus.valet.typing\nclass T\n" },
        .{ "words/W.kt", "package com.jossephus.valet.words\nimport com.jossephus.valet.typing.T\n" },
    });
    try std.testing.expectEqual(1, problems.len);
    try std.testing.expect(mem.find(u8, problems[0], "words may only import") != null);
}

test "a leaf importing the app is reported, including a root-package leaf" {
    var arena_state: std.heap.ArenaAllocator = .init(std.testing.allocator);
    defer arena_state.deinit();
    const problems = try checkSources(arena_state.allocator(), &.{
        .{ "TextSink.kt", "package com.jossephus.valet\nimport com.jossephus.valet.settings.S\ninterface TextSink\n" },
        .{ "settings/S.kt", "package com.jossephus.valet.settings\nclass S\n" },
    });
    try std.testing.expectEqual(1, problems.len);
    try std.testing.expect(mem.find(u8, problems[0], "root:TextSink may only import nothing") != null);
}

test "cycles between composition roots are reported" {
    var arena_state: std.heap.ArenaAllocator = .init(std.testing.allocator);
    defer arena_state.deinit();
    const problems = try checkSources(arena_state.allocator(), &.{
        .{ "MainActivity.kt", "package com.jossephus.valet\nimport com.jossephus.valet.ui.screens.Home\nclass MainActivity\n" },
        .{ "ui/screens/Home.kt", "package com.jossephus.valet.ui.screens\nimport com.jossephus.valet.MainActivity\nclass Home\n" },
    });
    try std.testing.expectEqual(1, problems.len);
    try std.testing.expect(mem.find(u8, problems[0], "package cycle") != null);
}

test "subpackages resolve to the longest known package" {
    var arena_state: std.heap.ArenaAllocator = .init(std.testing.allocator);
    defer arena_state.deinit();
    const problems = try checkSources(arena_state.allocator(), &.{
        .{ "ui/screens/C.kt", "package com.jossephus.valet.ui.screens\nclass C\n" },
        .{ "ui/screens/D/D.kt", "package com.jossephus.valet.ui.screens.Dictation\nimport com.jossephus.valet.ui.screens.C\n" },
        .{ "ui/keyboard/K.kt", "package com.jossephus.valet.ui.keyboard\nimport com.jossephus.valet.ui.screens.Dictation.D\n" },
    });
    try std.testing.expectEqual(1, problems.len);
    try std.testing.expect(mem.find(u8, problems[0], "ui.screens.Dictation.D") != null);
}
