package com.jossephus.valet.service.asr

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class DictationOptions(
    /** Recognizer language; null means the loaded model's own. */
    val language: String? = null,
    /** Beam width of the full-context passes; 0 = tinyasr's default (4). */
    val beam: Int = 0,
    val lowCpu: Boolean = false,
    /** Stop by itself when the end-of-turn head says the sentence ended. */
    val stopOnEndOfUtterance: Boolean = true,
    /** Context biasing text (e.g. the app or field the user is typing into). */
    val contextTitle: String? = null,
)

data class DictationStats(
    val audioSeconds: Double,
    val computeSeconds: Double,
    val lastPushMillis: Double,
) {
    /** How many times faster than realtime recognition is running. */
    val speedup: Double get() = if (computeSeconds > 0) audioSeconds / computeSeconds else 0.0
}

/** Callbacks, always delivered on the main thread. */
interface DictationListener {
    fun onStarted() {}

    fun onEvents(events: List<AsrEvent>, stats: DictationStats) {}

    /** Recording ended; the final events have been delivered. [error] is null on success. */
    fun onFinished(error: String?) {}
}

/**
 * One recording: reads 16 kHz float PCM from the mic and streams it into a
 * tinyasr session, all on [AsrEngine.dispatcher]. Pushes run ~100x faster than
 * realtime, so a blocking read followed by a push keeps up; AudioRecord's
 * multi-second buffer absorbs the occasional slow full-context re-decode.
 */
class Dictation internal constructor(
    private val context: Context,
    private val options: DictationOptions,
    private val listener: DictationListener,
) {
    private val stopRequested = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())
    private var job: Job? = null

    val isStopping: Boolean get() = stopRequested.get()

    /**
     * Starts as [DictationOptions.stopOnEndOfUtterance]; the keyboard turns it on
     * mid-recording when a press on the logo turns out to be a tap, not a hold.
     */
    @Volatile var stopOnEndOfUtterance: Boolean = options.stopOnEndOfUtterance

    /** Asks the recording to end; final events and [DictationListener.onFinished] follow. */
    fun stop() {
        stopRequested.set(true)
    }

    internal fun launchIn(scope: CoroutineScope) {
        job = scope.launch(AsrEngine.dispatcher) {
            val error =
                try {
                    run(AsrEngine.ensureLoaded(context))
                    null
                } catch (e: Exception) {
                    Log.e(TAG, "dictation failed", e)
                    e.message ?: e.toString()
                }
            main.post { listener.onFinished(error) }
        }
    }

    @SuppressLint("MissingPermission") // Callers check RECORD_AUDIO; a SecurityException is reported.
    private suspend fun CoroutineScope.run(models: Long) {
        val session = NativeAsrBridge.nativeSessionNew(models, options.language ?: AsrEngine.language(), options.beam, options.lowCpu)
        try {
            if (options.contextTitle != null) {
                NativeAsrBridge.nativeSessionSetContext(session, options.contextTitle, null, null, 0f)
            }
            val chunkSamples = SAMPLE_RATE * (AsrEngine.chunkMs().takeIf { it > 0 } ?: 100) / 1000
            val record = openRecorder(chunkSamples)
            try {
                record.startRecording()
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    throw IllegalStateException("microphone is busy")
                }
                main.post { listener.onStarted() }
                stream(session, record, chunkSamples)
            } finally {
                record.stop()
                record.release()
            }
            deliver(AsrEvents.parse(NativeAsrBridge.nativeSessionFinish(session)), stats)
        } finally {
            NativeAsrBridge.nativeSessionFree(session)
        }
    }

    private var stats = DictationStats(0.0, 0.0, 0.0)

    private fun CoroutineScope.stream(session: Long, record: AudioRecord, chunkSamples: Int) {
        val buffer = FloatArray(chunkSamples)
        var audio = 0.0
        var compute = 0.0
        while (isActive && !stopRequested.get()) {
            val read = record.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
            if (read < 0) throw IllegalStateException("AudioRecord.read failed: $read")
            if (read == 0) continue
            val started = SystemClock.elapsedRealtimeNanos()
            val json = NativeAsrBridge.nativeSessionPush(session, buffer, read)
            val pushSeconds = (SystemClock.elapsedRealtimeNanos() - started) / 1e9
            audio += read.toDouble() / SAMPLE_RATE
            compute += pushSeconds
            stats = DictationStats(audio, compute, pushSeconds * 1000)
            val events = AsrEvents.parse(json)
            // Deliver every chunk (~3/s), events or not, so live stats keep moving in silence.
            deliver(events, stats)
            if (stopOnEndOfUtterance &&
                events.any { it is AsrEvent.EndOfUtterance && it.sentenceEnded }
            ) {
                stopRequested.set(true)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openRecorder(chunkSamples: Int): AudioRecord {
        val minBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        // ~4 s of float audio so a slow re-decode never drops samples.
        val bufferBytes = maxOf(minBytes, chunkSamples * 4, SAMPLE_RATE * 4 * 4)
        val record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, CHANNEL, ENCODING, bufferBytes)
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("cannot open the microphone")
        }
        return record
    }

    private fun deliver(events: List<AsrEvent>, stats: DictationStats) {
        main.post { listener.onEvents(events, stats) }
    }

    private companion object {
        const val TAG = "Dictation"
        const val SAMPLE_RATE = 16_000
        const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        const val ENCODING = AudioFormat.ENCODING_PCM_FLOAT
    }
}
