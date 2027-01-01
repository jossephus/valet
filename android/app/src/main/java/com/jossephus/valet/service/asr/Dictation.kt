package com.jossephus.valet.service.asr

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * One recording: reads 16 kHz float PCM from the mic and streams it into a tinyasr session, all on
 * [AsrEngine.dispatcher]. Pushes run ~100x faster than realtime, so a blocking read followed by a
 * push keeps up; AudioRecord's multi-second buffer absorbs the occasional slow full-context
 * re-decode.
 */
internal class Dictation(
    private val onEvents: (List<AsrEvent>) -> Unit,
    private val onFinished: (String?) -> Unit,
) {
    @Volatile private var stopRequested = false
    @Volatile private var cancelled = false
    private val main = Handler(Looper.getMainLooper())
    // The keyboard enables auto-stop only after distinguishing a tap from a hold.
    @Volatile var stopOnEndOfUtterance = false

    /** Final events precede [onFinished] on the main thread. */
    fun stop() {
        stopRequested = true
    }

    /** Detach the editor immediately, including messages already queued on the main thread. */
    fun cancel() {
        cancelled = true
        stop()
    }

    fun start(context: Context, scope: CoroutineScope) {
        scope.launch(AsrEngine.dispatcher) {
            val error =
                try {
                    if (!stopRequested) run(AsrEngine.ensureLoaded(context))
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "dictation failed", e)
                    e.message ?: e.toString()
                }
            main.post { if (!cancelled) onFinished(error) }
        }
    }

    @SuppressLint(
        "MissingPermission"
    ) // Callers check RECORD_AUDIO; a SecurityException is reported.
    private fun CoroutineScope.run(models: Long) {
        if (stopRequested || !isActive) return
        val session = NativeAsrBridge.nativeSessionNew(models, AsrEngine.language())
        try {
            val chunkSamples = SAMPLE_RATE * (AsrEngine.chunkMs().takeIf { it > 0 } ?: 100) / 1000
            val record = openRecorder(chunkSamples)
            try {
                if (stopRequested || !isActive) return
                record.startRecording()
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    throw IllegalStateException("microphone is busy")
                }
                try {
                    stream(session, record, chunkSamples)
                } finally {
                    record.stop()
                }
            } finally {
                record.release()
            }
            if (!cancelled && isActive)
                deliver(AsrEvents.parse(NativeAsrBridge.nativeSessionFinish(session)))
        } finally {
            NativeAsrBridge.nativeSessionFree(session)
        }
    }

    private fun CoroutineScope.stream(session: Long, record: AudioRecord, chunkSamples: Int) {
        val buffer = FloatArray(chunkSamples)
        while (isActive && !stopRequested) {
            val read = record.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
            if (cancelled || !isActive) break
            if (read < 0) throw IllegalStateException("AudioRecord.read failed: $read")
            if (read == 0) continue
            val events = AsrEvents.parse(NativeAsrBridge.nativeSessionPush(session, buffer, read))
            deliver(events)
            if (
                stopOnEndOfUtterance &&
                    events.any { it is AsrEvent.EndOfUtterance && it.sentenceEnded }
            ) {
                break
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openRecorder(chunkSamples: Int): AudioRecord {
        val minBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        // ~4 s of float audio so a slow re-decode never drops samples.
        val bufferBytes = maxOf(minBytes, chunkSamples * 4, SAMPLE_RATE * 4 * 4)
        val record =
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                CHANNEL,
                ENCODING,
                bufferBytes,
            )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("cannot open the microphone")
        }
        return record
    }

    private fun deliver(events: List<AsrEvent>) {
        if (events.isNotEmpty()) main.post { if (!cancelled) onEvents(events) }
    }

    private companion object {
        const val TAG = "Dictation"
        const val SAMPLE_RATE = 16_000
        const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        const val ENCODING = AudioFormat.ENCODING_PCM_FLOAT
    }
}
