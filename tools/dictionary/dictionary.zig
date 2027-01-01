//! Builds Valet's Amharic word list from the AfriBERTa corpus.
//!
//! The keyboard downloads the result (it isn't in the APK); see Dictionaries.kt for the pinned URL
//! and checksum. The checksum covers the unpacked text, and rebuilding with the same input gives
//! the same text, so the app's checksum can be checked against this tool.
//!
//!   zig build run -Doptimize=ReleaseFast -- <afriberta amharic train.txt> am-words-1.txt.gz
//!
//! Output (gzipped UTF-8 text, one record per line, tab-separated):
//!   # comment lines (format version, source, license)
//!   w <word> <count>              words, most frequent first; line order = index
//!   n <index> <i1>,<i2>,...       the words that most often follow word <index>
//!
//! The corpus is castorini/afriberta-corpus (Apache-2.0) on Hugging Face, revision
//! `source_revision`, file amharic/train.zip.

const std = @import("std");
const Io = std.Io;
const Allocator = std.mem.Allocator;
const flate = std.compress.flate;

const source_revision = "d83da9653ef2a5f823c3693a28018e3009464522";
const format_version = 1;
/// Amharic glues prefixes and suffixes onto words, so a big list is needed: 100k words cover ~89%
/// of held-out text (20k only ~76%).
const max_words = 100_000;
/// Pairs seen fewer times are mostly noise from the news crawl.
const min_pair_count = 4;
const next_per_word = 6;

/// Ethiopic syllables only (U+1200–U+135A); punctuation and numerals split words.
const ethiopic_first = 0x1200;
const ethiopic_last = 0x135A;

const no_word = std.math.maxInt(u32);

pub fn main(init: std.process.Init) !void {
    const arena = init.arena.allocator();
    const io = init.io;
    const args = try init.minimal.args.toSlice(arena);
    if (args.len != 3) {
        std.debug.print("usage: {s} <afriberta amharic train.txt> <out.txt.gz>\n", .{args[0]});
        std.process.exit(2);
    }
    const corpus = try Io.Dir.cwd().readFileAlloc(io, args[1], arena, .unlimited);
    const list = try build(arena, corpus);
    try writeGzip(io, args[2], list.text);
    std.debug.print("{d} words, {d} with next words, {d} bytes -> {s}\n", .{
        list.words, list.with_next, list.text.len, args[2],
    });
}

const WordList = struct {
    text: []const u8,
    words: usize,
    with_next: usize,
};

fn build(arena: Allocator, corpus: []const u8) !WordList {
    var counts: Counts = .{};
    try counts.read(arena, corpus);
    const vocab = try rankVocab(arena, &counts);
    const next = try nextWords(arena, &counts, vocab.rank);
    return render(arena, &counts, vocab.ids, next);
}

/// Word and pair counts, with each distinct word interned as an id in order of first sight.
const Counts = struct {
    ids: std.StringHashMapUnmanaged(u32) = .empty,
    words: std.ArrayList([]const u8) = .empty,
    counts: std.ArrayList(u64) = .empty,
    /// (first id << 32 | second id) → times the second word directly followed the first.
    pairs: std.AutoHashMapUnmanaged(u64, u32) = .empty,

    /// Splits like Python reading the corpus as UTF-8 with errors="ignore" and universal
    /// newlines: invalid bytes vanish without splitting a word, and `\n`, `\r` or `\r\n` end a
    /// line. A line is a paragraph, so words on different lines never pair.
    fn read(self: *Counts, arena: Allocator, corpus: []const u8) !void {
        var word: std.ArrayList(u8) = .empty;
        var prev: u32 = no_word;
        var i: usize = 0;
        while (i < corpus.len) {
            const byte = corpus[i];
            if (byte == '\n' or byte == '\r') {
                prev = try self.endWord(arena, &word, prev);
                prev = no_word;
                i += 1;
                continue;
            }
            const decoded = decodeUtf8(corpus[i..]) orelse {
                i += 1; // Dropped, like errors="ignore": the word goes on.
                continue;
            };
            if (decoded.codepoint >= ethiopic_first and decoded.codepoint <= ethiopic_last) {
                try word.appendSlice(arena, corpus[i..][0..decoded.len]);
            } else {
                prev = try self.endWord(arena, &word, prev);
            }
            i += decoded.len;
        }
        _ = try self.endWord(arena, &word, prev);
    }

    /// Counts the word in `word` (if any) and its pair with `prev`; returns what `prev` becomes.
    fn endWord(self: *Counts, arena: Allocator, word: *std.ArrayList(u8), prev: u32) !u32 {
        if (word.items.len == 0) return prev;
        defer word.clearRetainingCapacity();
        const entry = try self.ids.getOrPut(arena, word.items);
        if (!entry.found_existing) {
            entry.key_ptr.* = try arena.dupe(u8, word.items);
            entry.value_ptr.* = @intCast(self.words.items.len);
            try self.words.append(arena, entry.key_ptr.*);
            try self.counts.append(arena, 0);
        }
        const id = entry.value_ptr.*;
        self.counts.items[id] += 1;
        if (prev != no_word) {
            const pair = try self.pairs.getOrPut(arena, (@as(u64, prev) << 32) | id);
            if (!pair.found_existing) pair.value_ptr.* = 0;
            pair.value_ptr.* += 1;
        }
        return id;
    }
};

const Decoded = struct { codepoint: u21, len: u3 };

/// Decodes one strict UTF-8 sequence (no overlongs, surrogates or values past U+10FFFF), as
/// Python's decoder accepts; null when `bytes` doesn't start with one.
fn decodeUtf8(bytes: []const u8) ?Decoded {
    const len = std.unicode.utf8ByteSequenceLength(bytes[0]) catch return null;
    if (bytes.len < len) return null;
    const codepoint = std.unicode.utf8Decode(bytes[0..len]) catch return null;
    return .{ .codepoint = codepoint, .len = len };
}

const Vocab = struct {
    /// Word ids, most frequent first.
    ids: []const u32,
    /// Word id → its index in `ids`, or `no_word` when it didn't make the list.
    rank: []const u32,
};

fn rankVocab(arena: Allocator, counts: *const Counts) !Vocab {
    const all = try arena.alloc(u32, counts.words.items.len);
    for (all, 0..) |*id, i| id.* = @intCast(i);
    // Ties broken by the word itself (UTF-8 byte order is code point order), so the output is
    // deterministic.
    std.mem.sortUnstable(u32, all, counts, struct {
        fn lessThan(c: *const Counts, a: u32, b: u32) bool {
            const ca = c.counts.items[a];
            const cb = c.counts.items[b];
            if (ca != cb) return ca > cb;
            return std.mem.lessThan(u8, c.words.items[a], c.words.items[b]);
        }
    }.lessThan);
    const ids = all[0..@min(all.len, max_words)];
    const rank = try arena.alloc(u32, all.len);
    @memset(rank, no_word);
    for (ids, 0..) |id, index| rank[id] = @intCast(index);
    return .{ .ids = ids, .rank = rank };
}

const Next = struct { from: u32, count: u32, to: u32 };

/// Pairs frequent enough to keep, between listed words, sorted by word index, then most frequent
/// follower first (ties by the follower's index).
fn nextWords(arena: Allocator, counts: *const Counts, rank: []const u32) ![]const Next {
    var next: std.ArrayList(Next) = .empty;
    var it = counts.pairs.iterator();
    while (it.next()) |pair| {
        const count = pair.value_ptr.*;
        if (count < min_pair_count) continue;
        const from = rank[@intCast(pair.key_ptr.* >> 32)];
        const to = rank[@intCast(pair.key_ptr.* & 0xFFFF_FFFF)];
        if (from == no_word or to == no_word) continue;
        try next.append(arena, .{ .from = from, .count = count, .to = to });
    }
    std.mem.sortUnstable(Next, next.items, {}, struct {
        fn lessThan(_: void, a: Next, b: Next) bool {
            if (a.from != b.from) return a.from < b.from;
            if (a.count != b.count) return a.count > b.count;
            return a.to < b.to;
        }
    }.lessThan);
    return next.items;
}

fn render(arena: Allocator, counts: *const Counts, ids: []const u32, next: []const Next) !WordList {
    var out: Io.Writer.Allocating = .init(arena);
    const w = &out.writer;
    try w.print("# valet-dict {d} am\n", .{format_version});
    try w.print("# source castorini/afriberta-corpus@{s} amharic/train\n", .{source_revision});
    try w.writeAll("# license Apache-2.0 (AfriBERTa corpus, Ogueji et al. 2021)\n");
    for (ids) |id| try w.print("w\t{s}\t{d}\n", .{ counts.words.items[id], counts.counts.items[id] });

    var with_next: usize = 0;
    var i: usize = 0;
    while (i < next.len) {
        const from = next[i].from;
        var end = i;
        while (end < next.len and next[end].from == from) end += 1;
        try w.print("n\t{d}\t", .{from});
        for (next[i..@min(end, i + next_per_word)], 0..) |n, k| {
            if (k > 0) try w.writeByte(',');
            try w.print("{d}", .{n.to});
        }
        try w.writeByte('\n');
        with_next += 1;
        i = end;
    }
    return .{ .text = out.written(), .words = ids.len, .with_next = with_next };
}

/// Level 9 gzip with a zero mtime in the header, so the archive is reproducible too.
fn writeGzip(io: Io, path: []const u8, text: []const u8) !void {
    var file = try Io.Dir.cwd().createFile(io, path, .{});
    defer file.close(io);
    var file_buffer: [64 * 1024]u8 = undefined;
    var file_writer = file.writer(io, &file_buffer);
    var window: [flate.max_window_len]u8 = undefined;
    var gzip = try flate.Compress.init(&file_writer.interface, &window, .gzip, .level_9);
    try gzip.writer.writeAll(text);
    try gzip.finish();
    try file_writer.interface.flush();
}

// ---- Tests ----

fn testBuild(corpus: []const u8) ![]const u8 {
    var arena: std.heap.ArenaAllocator = .init(std.testing.allocator);
    const list = try build(arena.allocator(), corpus);
    // Copy out so the arena can go; tests compare the text only.
    const text = try std.testing.allocator.dupe(u8, list.text);
    arena.deinit();
    return text;
}

/// `text` `times` times over; call at comptime.
fn repeat(comptime text: []const u8, comptime times: usize) []const u8 {
    var out: []const u8 = "";
    for (0..times) |_| out = out ++ text;
    return out;
}

const header =
    "# valet-dict 1 am\n" ++
    "# source castorini/afriberta-corpus@" ++ source_revision ++ " amharic/train\n" ++
    "# license Apache-2.0 (AfriBERTa corpus, Ogueji et al. 2021)\n";

test "words are ranked by count, ties by code point" {
    const text = try testBuild("ለ ሀ ለ, መ 12 ሀ\n");
    defer std.testing.allocator.free(text);
    try std.testing.expectEqualStrings(header ++ "w\tሀ\t2\nw\tለ\t2\nw\tመ\t1\n", text);
}

test "frequent pairs become next words, most frequent first" {
    const corpus = comptime repeat("ሰላም ነው\n", 5) ++ repeat("ሰላም ሁን\n", 4) ++ repeat("ሰላም ዋለ\n", 3);
    const text = try testBuild(corpus);
    defer std.testing.allocator.free(text);
    try std.testing.expectEqualStrings(
        header ++ "w\tሰላም\t12\nw\tነው\t5\nw\tሁን\t4\nw\tዋለ\t3\nn\t0\t1,2\n",
        text,
    );
}

test "words on different lines never pair, whatever the line ending" {
    const text = try testBuild(comptime repeat("ሀ\nለ\r\nሀ\rለ\n", 4));
    defer std.testing.allocator.free(text);
    try std.testing.expectEqualStrings(header ++ "w\tሀ\t8\nw\tለ\t8\n", text);
}

test "invalid bytes vanish without splitting a word" {
    const text = try testBuild("ሀ\xffለ ሀ\xe1\x88ለ\n");
    defer std.testing.allocator.free(text);
    try std.testing.expectEqualStrings(header ++ "w\tሀለ\t2\n", text);
}

test "letters outside U+1200–U+135A split words" {
    // ፛ (U+135B) is past the range; ፡ (U+1361) is the Ethiopic wordspace.
    const text = try testBuild("ሀ\u{135B}ለ፡መ\n");
    defer std.testing.allocator.free(text);
    try std.testing.expectEqualStrings(header ++ "w\tሀ\t1\nw\tለ\t1\nw\tመ\t1\n", text);
}
