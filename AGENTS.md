# AGENTS.md

## Zig Development

Always use `zigdoc` to discover APIs for the Zig standard library and any third-party dependencies.

Examples:
```bash
zigdoc std.fs
zigdoc std.posix.getuid
zigdoc ghostty-vt.Terminal
zigdoc vaxis.Window
```

## Common Zig Patterns

These patterns reflect current Zig APIs and may differ from older documentation.

**ArrayList:**
```zig
var list: std.ArrayList(u32) = .empty;
defer list.deinit(allocator);
try list.append(allocator, 42);
```

**stdout/stderr Writer:**
```zig
var buf: [4096]u8 = undefined;
const writer = std.fs.File.stdout().writer(&buf);
defer writer.flush() catch {};
try writer.print("hello {s}\n", .{"world"});
```

**build.zig executable/test:**
```zig
b.addExecutable(.{
    .name = "foo",
    .root_module = b.createModule(.{
        .root_source_file = b.path("src/main.zig"),
        .target = target,
        .optimize = optimize,
    }),
});
```

## Zig Code Style

**Naming:**
- `camelCase` for functions and methods
- `snake_case` for variables and parameters
- `PascalCase` for types, structs, and enums
- `SCREAMING_SNAKE_CASE` for constants

**Struct initialization:** Prefer explicit type annotation with anonymous literals:
```zig
const foo: Type = .{ .field = value };  // Good
const foo = Type{ .field = value };     // Avoid
```

**File structure:**
1. `//!` doc comment describing the module
2. `const Self = @This();` (for self-referential types)
3. Imports: `std` → `builtin` → project modules
4. `const log = std.log.scoped(.module_name);`

**Functions:** Order methods as `init` → `deinit` → public API → private helpers

**Memory:** Pass allocators explicitly, use `errdefer` for cleanup on error

**Documentation:** Use `///` for public API, `//` for implementation notes. Always explain *why*, not just *what*.

**Tests:** Inline in the same file, register in src/main.zig test block

## Safety Conventions

Inspired by [TigerStyle](https://github.com/tigerbeetle/tigerbeetle/blob/main/docs/TIGER_STYLE.md).

**Assertions:**
- Add assertions that catch real bugs, not trivially true statements
- Focus on API boundaries and state transitions where invariants matter
- Good: bounds checks, null checks before dereference, state machine transitions
- Avoid: asserting something immediately after setting it, checking internal function arguments

**Function size:**
- Soft limit of 70 lines per function
- Centralize control flow (switch/if) in parent functions
- Push pure computation to helper functions

**Comments:**
- Explain *why* the code exists, not *what* it does
- Document non-obvious thresholds, timing values, protocol details

## Progress Tracking

- Keep `.plans/progress.txt` updated whenever a feature is fixed, completed, or materially advanced.
- After each feature-level change, update the relevant phase/task status and append a dated progress log entry.
- Do not defer progress updates; treat them as part of the same change.

## Valet layout

- `native/src/bridge/valet_asr.zig`: JNI exports for `com.jossephus.valet.service.asr.NativeAsrBridge`.
  Keep the Kotlin `external fun` signatures and the Zig export names in sync; the version script
  only exports `Java_*`.
- tinyasr is a lazy source archive in `native/build.zig.zon`. `native/build/tinyasr.zig`
  runs Cargo with `--frozen` on upstream's manifest and links the staticlib into the JNI
  library. `native/rust-toolchain.toml` pins Rust. To bump, run `sh ../tools/tinyasr/package.sh
  <full-upstream-sha>` from `native/`, publish the resulting tarball as a GitHub prerelease
  asset (tag = filename without `.tar.gz`, `--latest=false`), then update the SHA comment,
  URL and printed Zig hash. Only upload the archive to the release; don't commit it.
- `native/src/bridge/tinyasr.zig`: hand-written externs for tinyasr's C API. When bumping the
  tinyasr rev, diff its `include/tinyasr.h` and update these plus `api_version`.
- Voice models are not in the APK: the app downloads the picked one on first use. The catalog is
  `VoiceModels.kt` (each entry pins URLs, SHA-256s and sizes); `AsrModels` downloads and tracks
  the selected model. A new runtime is a new `VoiceModel` subclass plus a branch in
  `AsrEngine.load`. Never commit model files.
- The Amharic word list (suggestions) is also downloaded, not shipped: `tools/dictionary/build.py`
  builds it reproducibly from the AfriBERTa corpus (Apache-2.0, pinned revision);
  `Dictionaries.kt` pins its URL (a GitHub release asset), SHA-256 and sizes. Rebuild and bump
  the file name (`am-words-N`) together with those. Ranking lives in `Lexicon`; `Spelling.key`
  folds letters that sound alike (ሀ/ሐ/ኀ, ሰ/ሠ, አ/ዐ, ጸ/ፀ).
- tinyasr objects are not thread-safe: every native call goes through `AsrEngine.dispatcher`.

## Android package layering

`make archlint` (run in CI) enforces this; the rules table is in `tools/archlint/archlint.zig`.

- Leaves import nothing from the app: `download/` (Downloader, FileInstaller, DownloadableFile),
  `settings/` (ValetSettings, KeyboardLanguage, AmharicLayout), `ui/theme/`, and the root-package
  `TextSink.kt` (TextSink, MAX_WORD).
- Features never import each other: `typing/` (TypingSession, AmharicPhonetic, Ethiopic) may use
  settings and TextSink; `words/` (Dictionaries, Lexicon, Suggestions) may use download and
  TextSink; `service/asr/` (voice) may use download; `clipboard/` uses nothing.
- `ui/keyboard/` is a renderer: plain data in, `KeyboardActions` out. It may use settings,
  `ui/theme` and `R`, and owns its own types (`ClipItem`, `ShiftState`).
- Composition roots wire features together and may import anything, but no cycles:
  `service/ime/` (ValetInputMethodService, Editor), `ui/screens/`, `MainActivity`.
