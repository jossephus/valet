//! Re-exports tinyasr so its `#[no_mangle]` C API (`tinyasr_*`) lands in this
//! staticlib. The Zig JNI bridge links the archive and calls that API.
pub use tinyasr::*;
