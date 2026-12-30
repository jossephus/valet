package com.jossephus.valet.service.asr

import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Process-wide owner of the loaded models and the single thread every tinyasr
 * call runs on. The thread is pinned to the big cores before the first load so
 * tinyasr's worker threads (which inherit affinity) land there too.
 */
object AsrEngine {
    private const val TAG = "AsrEngine"

    sealed interface State {
        data object Idle : State
        data object Loading : State

        /** The model files aren't downloaded yet; see [AsrModels]. */
        data object NeedsModel : State
        data class Ready(val loadMillis: Long, val threads: Int, val chunkMs: Int) : State
        data class Failed(val message: String) : State
    }

    private val executor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                runnable.run()
            }, "valet-asr")
        }

    /** The only dispatcher that may touch native handles. */
    internal val dispatcher = executor.asCoroutineDispatcher()

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    // Confined to [dispatcher].
    private var models = 0L
    private var chunkMs = 0

    /** Loads the models if needed; returns the native handle. Safe to call repeatedly. */
    suspend fun ensureLoaded(context: Context): Long =
        withContext(dispatcher) {
            if (models != 0L) return@withContext models
            _state.value = State.Loading
            try {
                val started = SystemClock.elapsedRealtime()
                val paths = AsrModels.paths(context.applicationContext)
                val threads = pinToBigCores()
                models = NativeAsrBridge.nativeLoad(paths.asr.path, paths.vad.path, paths.para?.path, threads)
                chunkMs = NativeAsrBridge.nativeChunkMs(models)
                val elapsed = SystemClock.elapsedRealtime() - started
                Log.i(TAG, "tinyasr v${NativeAsrBridge.nativeVersion()} loaded in $elapsed ms, $threads threads")
                _state.value = State.Ready(elapsed, threads, chunkMs)
                models
            } catch (e: ModelsMissingException) {
                _state.value = State.NeedsModel
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "model load failed", e)
                _state.value = State.Failed(e.message ?: e.toString())
                throw e
            }
        }

    // Main thread only. The keyboard and the test screen share one mic and one
    // ASR thread, so a new dictation ends the previous one (which finishes
    // within a chunk and reports onFinished to its owner) instead of queueing
    // forever behind it.
    private var active: Dictation? = null

    /** Starts recording + recognition, stopping any dictation already running. */
    fun startDictation(
        context: Context,
        scope: CoroutineScope,
        options: DictationOptions,
        listener: DictationListener,
    ): Dictation {
        active?.stop()
        return Dictation(context.applicationContext, options, listener).also {
            active = it
            it.launchIn(scope)
        }
    }

    internal fun chunkMs(): Int = chunkMs

    /**
     * Picks the cores whose cpu_capacity is within 10% of the largest (the
     * "fastest cluster" tinyasr recommends) and pins the current thread to them.
     * Returns the thread count to give tinyasr.
     */
    private fun pinToBigCores(): Int {
        val capacities = generateSequence(0) { it + 1 }
            .map { File("/sys/devices/system/cpu/cpu$it/cpu_capacity") }
            .takeWhile { it.exists() }
            .map { file -> file.readText().trim().toIntOrNull() ?: 0 }
            .toList()
        val max = capacities.maxOrNull() ?: 0
        if (max <= 0) {
            // No capacity info (e.g. emulators): cores are presumably uniform.
            return Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        }
        val big = capacities.indices.filter { capacities[it] * 10 >= max * 9 }.toIntArray()
        val pinned = NativeAsrBridge.nativePinCurrentThread(big)
        Log.i(TAG, "big cores ${big.joinToString()} (pinned=$pinned) of capacities $capacities")
        return if (pinned) big.size else 1
    }
}
