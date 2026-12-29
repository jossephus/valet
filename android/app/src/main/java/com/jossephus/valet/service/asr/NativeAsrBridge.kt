package com.jossephus.valet.service.asr

import java.io.IOException

/**
 * JNI surface of `libvalet_jni.so` (zig-src/src/bridge/valet_asr.zig).
 *
 * Handles are native pointers. tinyasr objects are not thread-safe, so every
 * call for a given handle must come from the same thread ([AsrEngine] owns it).
 * Event JSON comes back as UTF-8 bytes; use [AsrEvents.parse] on them.
 */
internal object NativeAsrBridge {
    init {
        System.loadLibrary("valet_jni")
    }

    external fun nativeVersion(): Int

    /** Pins the calling thread to [cpus]; tinyasr's workers inherit it. */
    external fun nativePinCurrentThread(cpus: IntArray): Boolean

    @Throws(IOException::class)
    external fun nativeLoad(asrPath: String, vadPath: String, paraPath: String?, threads: Int): Long

    external fun nativeFree(models: Long)

    external fun nativeChunkMs(models: Long): Int

    @Throws(IOException::class)
    external fun nativeSessionNew(models: Long, lang: String, beam: Int, lowCpu: Boolean): Long

    external fun nativeSessionSetContext(
        session: Long,
        title: String?,
        description: String?,
        caption: String?,
        score: Float,
    )

    external fun nativeSessionPush(session: Long, pcm: FloatArray, count: Int): ByteArray?

    external fun nativeSessionFinish(session: Long): ByteArray?

    external fun nativeSessionFree(session: Long)
}
