//! Hand-written declarations of tinyasr's C API (include/tinyasr.h, API version
//! 10), the subset valet uses. tinyasr comes in as a cargo git dependency, so
//! its header has no stable path to translate; keep these in sync with the
//! header at the rev pinned in zig-src/tinyasr/Cargo.toml.
pub const Models = opaque {};
pub const Session = opaque {};

/// The API version these declarations were written against; checked at load.
pub const api_version = 10;

pub extern fn tinyasr_version() u32;

pub extern fn tinyasr_load_file(asr_path: [*:0]const u8, vad_path: [*:0]const u8, err: [*]u8, err_len: usize) ?*Models;
pub extern fn tinyasr_set_para_file(m: *Models, para_path: [*:0]const u8, err: [*]u8, err_len: usize) c_int;
pub extern fn tinyasr_free(m: ?*Models) void;
pub extern fn tinyasr_chunk_ms(m: ?*const Models) u32;
pub extern fn tinyasr_set_threads(m: *Models, threads: u32) void;

pub extern fn tinyasr_session_new(
    m: *const Models,
    lang: [*:0]const u8,
    clock: ?*const fn () callconv(.c) f64,
    beam: u32,
    low_cpu: c_int,
    err: [*]u8,
    err_len: usize,
) ?*Session;
pub extern fn tinyasr_session_push(s: ?*Session, pcm: [*]const f32, n: usize) ?[*:0]const u8;
pub extern fn tinyasr_session_finish(s: ?*Session) ?[*:0]const u8;
pub extern fn tinyasr_session_set_context(
    s: ?*Session,
    title: ?[*:0]const u8,
    description: ?[*:0]const u8,
    caption: ?[*:0]const u8,
    score: f32,
) void;
pub extern fn tinyasr_session_free(s: ?*Session) void;
