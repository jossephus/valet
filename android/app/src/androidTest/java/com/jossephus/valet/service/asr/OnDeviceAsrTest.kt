package com.jossephus.valet.service.asr

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end check of the native stack on a device: real models, a real Amharic clip streamed
 * through a live session as fast as possible.
 *
 * Copy 16 kHz mono WAVs (int16 or float32) into the app's files dir first; they're not part of the
 * repo (`run-as` works because debug builds are debuggable): adb push clip.wav /data/local/tmp/ adb
 * shell "run-as com.jossephus.valet sh -c 'mkdir -p files/asr-test && cat >
 * files/asr-test/clip.wav' < /data/local/tmp/clip.wav"
 */
@RunWith(AndroidJUnit4::class)
class OnDeviceAsrTest {
    @Test
    fun streamsClipsThroughLiveSession() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val clips =
            File(context.filesDir, "asr-test")
                .listFiles { f -> f.extension == "wav" }
                ?.sortedBy { it.name }
                .orEmpty()
        assumeTrue("no clips pushed to asr-test/", clips.isNotEmpty())

        val models = AsrEngine.ensureLoaded(context)
        Log.i(TAG, "engine: ${AsrEngine.state.value}")
        val empty = mutableListOf<String>()
        for (clip in clips) {
            val pcm = readWav(clip)
            val (text, computeSeconds) =
                withContext(AsrEngine.dispatcher) { transcribe(models, pcm) }
            val audioSeconds = pcm.size / 16_000.0
            Log.i(
                TAG,
                "%s: %.1f s audio in %.2f s = %.0fx realtime"
                    .format(clip.name, audioSeconds, computeSeconds, audioSeconds / computeSeconds),
            )
            Log.i(TAG, "${clip.name} text: $text")
            if (text.isBlank()) empty += clip.name
        }
        assertTrue("no text for $empty", empty.isEmpty())
    }

    private fun transcribe(models: Long, pcm: FloatArray): Pair<String, Double> {
        val session = NativeAsrBridge.nativeSessionNew(models, "am")
        val chunk = 16 * (AsrEngine.chunkMs().takeIf { it > 0 } ?: 100)
        val words = mutableListOf<AsrWord>()
        val counts = sortedMapOf<String, Int>()
        fun absorb(events: List<AsrEvent>) =
            events.forEach { event ->
                counts.merge(event::class.simpleName ?: "?", 1, Int::plus)
                when (event) {
                    is AsrEvent.Commit -> words += event.words
                    is AsrEvent.Replace -> {
                        words.clear()
                        words += event.words
                    }
                    else -> Unit
                }
            }
        val started = System.nanoTime()
        try {
            val buffer = FloatArray(chunk)
            var offset = 0
            while (offset < pcm.size) {
                val n = minOf(chunk, pcm.size - offset)
                System.arraycopy(pcm, offset, buffer, 0, n)
                absorb(AsrEvents.parse(NativeAsrBridge.nativeSessionPush(session, buffer, n)))
                offset += n
            }
            val finish = NativeAsrBridge.nativeSessionFinish(session)
            Log.i(TAG, "finish: ${finish?.decodeToString()?.take(300)}")
            absorb(AsrEvents.parse(finish))
            Log.i(TAG, "events: $counts")
        } finally {
            NativeAsrBridge.nativeSessionFree(session)
        }
        return AsrText.join(words) to (System.nanoTime() - started) / 1e9
    }

    /** Minimal RIFF reader: mono 16 kHz, PCM int16 (format 1) or float32 (format 3). */
    private fun readWav(file: File): FloatArray {
        val bytes = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        var format = 1
        var pos = 12
        while (pos + 8 <= bytes.limit()) {
            val id = String(ByteArray(4) { bytes.get(pos + it) }, Charsets.US_ASCII)
            val size = bytes.getInt(pos + 4)
            val body = pos + 8
            when (id) {
                "fmt " -> format = bytes.getShort(body).toInt()
                "data" -> {
                    val end = minOf(body + size, bytes.limit())
                    return if (format == 3) {
                        FloatArray((end - body) / 4) { bytes.getFloat(body + it * 4) }
                    } else {
                        FloatArray((end - body) / 2) { bytes.getShort(body + it * 2) / 32768f }
                    }
                }
            }
            pos = body + size + (size and 1)
        }
        error("${file.name}: no data chunk")
    }

    private companion object {
        const val TAG = "OnDeviceAsrTest"
    }
}
