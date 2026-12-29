//! JNI bridge between `com.jossephus.valet.service.asr.NativeAsrBridge` and
//! tinyasr's C API. Handles are raw pointers passed to Kotlin as `long`.
//!
//! tinyasr objects are not thread-safe, so Kotlin makes every call for one
//! session (and the model load) from a single dedicated thread. Event JSON goes
//! back as a `byte[]` of UTF-8 rather than a `String`: `NewStringUTF` expects
//! modified UTF-8, which mangles characters outside the BMP.
const std = @import("std");
const c = @import("c");
const asr = @import("tinyasr.zig");

const allocator = std.heap.c_allocator;
const log_tag = "ValetAsr";
const err_capacity = 512;

export fn Java_com_jossephus_valet_service_asr_NativeAsrBridge_nativeVersion(env: *c.JNIEnv, thiz: c.jobject) callconv(.c) c.jint {
    _ = env;
    _ = thiz;
    return @intCast(asr.tinyasr_version());
}

/// Pins the calling thread to `cpus`. tinyasr's worker threads inherit the
/// affinity of the thread that starts them, so calling this on the ASR thread
/// before the first session keeps all its work on the big cores.
export fn Java_com_jossephus_valet_service_asr_NativeAsrBridge_nativePinCurrentThread(env: *c.JNIEnv, thiz: c.jobject, cpus: c.jintArray) callconv(.c) c.jboolean {
    _ = thiz;
    if (cpus == null) return c.JNI_FALSE;
    const count = env.*.*.GetArrayLength.?(env, cpus);
    if (count <= 0) return c.JNI_FALSE;

    var ids: [std.os.linux.CPU_SETSIZE]c.jint = undefined;
    const n: usize = @min(@as(usize, @intCast(count)), ids.len);
    env.*.*.GetIntArrayRegion.?(env, cpus, 0, @intCast(n), &ids);

    var set: std.os.linux.cpu_set_t = @splat(0);
    const bits_per_word = @bitSizeOf(usize);
    for (ids[0..n]) |id| {
        if (id < 0 or id >= std.os.linux.CPU_SETSIZE) continue;
        const cpu: usize = @intCast(id);
        set[cpu / bits_per_word] |= @as(usize, 1) << @intCast(cpu % bits_per_word);
    }
    std.os.linux.sched_setaffinity(0, &set) catch |err| {
        log(5, "sched_setaffinity failed: {s}", .{@errorName(err)});
        return c.JNI_FALSE;
    };
    return c.JNI_TRUE;
}

/// Loads the recognizer and VAD from disk, plus the optional paragraph model.
/// Returns 0 and throws IOException on failure.
export fn Java_com_jossephus_valet_service_asr_NativeAsrBridge_nativeLoad(
    env: *c.JNIEnv,
    thiz: c.jobject,
    asr_path: c.jstring,
    vad_path: c.jstring,
    para_path: c.jstring,
    threads: c.jint,
) callconv(.c) c.jlong {
    _ = thiz;
    const asr_z = dupJavaString(env, asr_path) orelse return throwIo(env, "missing ASR model path");
    defer allocator.free(asr_z);
    const vad_z = dupJavaString(env, vad_path) orelse return throwIo(env, "missing VAD model path");
    defer allocator.free(vad_z);

    // The externs in tinyasr.zig are hand-written for one API version.
    if (asr.tinyasr_version() != asr.api_version) return throwIo(env, "tinyasr API version mismatch with tinyasr.zig");

    var err: [err_capacity]u8 = @splat(0);
    const models = asr.tinyasr_load_file(asr_z.ptr, vad_z.ptr, &err, err.len) orelse
        return throwIo(env, errText(&err));

    if (dupJavaString(env, para_path)) |para_z| {
        defer allocator.free(para_z);
        // Paragraphing is a nicety; a bad .tpar shouldn't stop dictation.
        if (asr.tinyasr_set_para_file(models, para_z.ptr, &err, err.len) == 0) {
            log(5, "tinypar disabled: {s}", .{errText(&err)});
        }
    }
    if (threads > 1) asr.tinyasr_set_threads(models, @intCast(threads));
    log(4, "models loaded, chunk {d} ms, {d} threads", .{ asr.tinyasr_chunk_ms(models), threads });
    return @intCast(@intFromPtr(models));
}

export fn Java_com_jossephus_valet_service_asr_NativeAsrBridge_nativeFree(env: *c.JNIEnv, thiz: c.jobject, models: c.jlong) callconv(.c) void {
    _ = env;
    _ = thiz;
    asr.tinyasr_free(modelsPtr(models));
}

export fn Java_com_jossephus_valet_service_asr_NativeAsrBridge_nativeChunkMs(env: *c.JNIEnv, thiz: c.jobject, models: c.jlong) callconv(.c) c.jint {
    _ = env;
    _ = thiz;
    return @intCast(asr.tinyasr_chunk_ms(modelsPtr(models)));
}

/// Starts a live session. Returns 0 and throws IOException on failure.
export fn Java_com_jossephus_valet_service_asr_NativeAsrBridge_nativeSessionNew(
    env: *c.JNIEnv,
    thiz: c.jobject,
    models: c.jlong,
    lang: c.jstring,
    beam: c.jint,
    low_cpu: c.jboolean,
) callconv(.c) c.jlong {
    _ = thiz;
    const m = modelsPtr(models) orelse return throwIo(env, "models not loaded");
    const lang_z = dupJavaString(env, lang) orelse return throwIo(env, "missing language");
    defer allocator.free(lang_z);

    var err: [err_capacity]u8 = @splat(0);
    const session = asr.tinyasr_session_new(
        m,
        lang_z.ptr,
        &monotonicSeconds,
        @intCast(@max(beam, 0)),
        @intFromBool(low_cpu != c.JNI_FALSE),
        &err,
        err.len,
    ) orelse return throwIo(env, errText(&err));
    return @intCast(@intFromPtr(session));
}

export fn Java_com_jossephus_valet_service_asr_NativeAsrBridge_nativeSessionSetContext(
    env: *c.JNIEnv,
    thiz: c.jobject,
    session: c.jlong,
    title: c.jstring,
    description: c.jstring,
    caption: c.jstring,
    score: c.jfloat,
) callconv(.c) void {
    _ = thiz;
    const title_z = dupJavaString(env, title);
    defer if (title_z) |s| allocator.free(s);
    const description_z = dupJavaString(env, description);
    defer if (description_z) |s| allocator.free(s);
    const caption_z = dupJavaString(env, caption);
    defer if (caption_z) |s| allocator.free(s);
    asr.tinyasr_session_set_context(sessionPtr(session), optPtr(title_z), optPtr(description_z), optPtr(caption_z), score);
}

/// Feeds `count` samples of 16 kHz mono float PCM; returns the event JSON.
export fn Java_com_jossephus_valet_service_asr_NativeAsrBridge_nativeSessionPush(
    env: *c.JNIEnv,
    thiz: c.jobject,
    session: c.jlong,
    pcm: c.jfloatArray,
    count: c.jint,
) callconv(.c) c.jbyteArray {
    _ = thiz;
    const s = sessionPtr(session) orelse return null;
    if (pcm == null or count <= 0) return null;
    const len = env.*.*.GetArrayLength.?(env, pcm);
    const n: usize = @intCast(@min(count, len));

    // Copy out instead of GetPrimitiveArrayCritical: a push can run a full
    // re-decode, and holding a critical section that long stalls the GC.
    const samples = allocator.alloc(f32, n) catch return null;
    defer allocator.free(samples);
    env.*.*.GetFloatArrayRegion.?(env, pcm, 0, @intCast(n), samples.ptr);

    return jsonBytes(env, asr.tinyasr_session_push(s, samples.ptr, n));
}

export fn Java_com_jossephus_valet_service_asr_NativeAsrBridge_nativeSessionFinish(env: *c.JNIEnv, thiz: c.jobject, session: c.jlong) callconv(.c) c.jbyteArray {
    _ = thiz;
    return jsonBytes(env, asr.tinyasr_session_finish(sessionPtr(session)));
}

export fn Java_com_jossephus_valet_service_asr_NativeAsrBridge_nativeSessionFree(env: *c.JNIEnv, thiz: c.jobject, session: c.jlong) callconv(.c) void {
    _ = env;
    _ = thiz;
    asr.tinyasr_session_free(sessionPtr(session));
}

fn modelsPtr(handle: c.jlong) ?*asr.Models {
    return @ptrFromInt(@as(usize, @intCast(handle)));
}

fn sessionPtr(handle: c.jlong) ?*asr.Session {
    return @ptrFromInt(@as(usize, @intCast(handle)));
}

fn monotonicSeconds() callconv(.c) f64 {
    var ts: c.struct_timespec = undefined;
    if (c.clock_gettime(c.CLOCK_MONOTONIC, &ts) != 0) return 0;
    return @as(f64, @floatFromInt(ts.tv_sec)) + @as(f64, @floatFromInt(ts.tv_nsec)) / std.time.ns_per_s;
}

/// tinyasr owns the returned string until the next call on the object, so it
/// is copied into a Java byte[] right away.
fn jsonBytes(env: *c.JNIEnv, json: ?[*:0]const u8) c.jbyteArray {
    const text = std.mem.span(json orelse return null);
    const array = env.*.*.NewByteArray.?(env, @intCast(text.len));
    if (array == null) return null;
    env.*.*.SetByteArrayRegion.?(env, array, 0, @intCast(text.len), @ptrCast(text.ptr));
    return array;
}

fn errText(err: []const u8) []const u8 {
    const len = std.mem.indexOfScalar(u8, err, 0) orelse err.len;
    return if (len == 0) "unknown tinyasr error" else err[0..len];
}

fn optPtr(text: ?[:0]u8) ?[*:0]const u8 {
    return if (text) |t| t.ptr else null;
}

fn dupJavaString(env: *c.JNIEnv, value: c.jstring) ?[:0]u8 {
    if (value == null) return null;
    const chars = env.*.*.GetStringUTFChars.?(env, value, null);
    if (chars == null) return null;
    defer env.*.*.ReleaseStringUTFChars.?(env, value, chars);
    return allocator.dupeSentinel(u8, std.mem.span(chars), 0) catch null;
}

/// Throws java.io.IOException and returns 0 so callers can `return throwIo(...)`.
fn throwIo(env: *c.JNIEnv, message: []const u8) c.jlong {
    log(6, "{s}", .{message});
    const class = env.*.*.FindClass.?(env, "java/io/IOException");
    if (class == null) return 0;
    var buf: [err_capacity]u8 = undefined;
    const message_z = std.fmt.bufPrintSentinel(&buf, "{s}", .{message}, 0) catch "tinyasr error";
    _ = env.*.*.ThrowNew.?(env, class, message_z.ptr);
    return 0;
}

fn log(priority: c_int, comptime fmt: []const u8, args: anytype) void {
    var buf: [1024]u8 = undefined;
    const line = std.fmt.bufPrint(&buf, fmt, args) catch return;
    _ = c.__android_log_print(priority, log_tag, "%.*s", @as(c_int, @intCast(line.len)), line.ptr);
}
