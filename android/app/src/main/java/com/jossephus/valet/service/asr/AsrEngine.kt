package com.jossephus.valet.service.asr

import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.jossephus.valet.download.FileInstaller
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * A loaded model: the native [handle] plus what a session needs to use it. Only valid on
 * [AsrEngine.dispatcher] until the next load or release.
 */
data class LoadedModel(val handle: Long, val chunkMs: Int, val language: String)

/**
 * Process-wide owner of the loaded models and the single thread every tinyasr call runs on. The
 * thread is pinned to the big cores before the first load so tinyasr's worker threads (which
 * inherit affinity) land there too.
 */
object AsrEngine {
    private const val TAG = "AsrEngine"

    sealed interface State {
        data object Idle : State

        data object Loading : State

        /** The model files aren't downloaded yet; see [AsrModels]. */
        data object NeedsModel : State

        data object Ready : State

        data class Failed(val message: String) : State
    }

    private val executor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(
                {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                    runnable.run()
                },
                "valet-asr",
            )
        }

    /** The only dispatcher that may touch native handles. */
    internal val dispatcher = executor.asCoroutineDispatcher()

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    // Confined to [dispatcher].
    private var current: LoadedModel? = null
    private var loaded: VoiceModel? = null

    /**
     * Loads the selected model if needed, replacing a different one loaded before. Safe to call
     * repeatedly. Freeing the old handle here is safe because a dictation holds this thread for its
     * whole session, so none can be using it.
     */
    suspend fun ensureLoaded(context: Context): LoadedModel =
        withContext(dispatcher) {
            val model = AsrModels.selected(context)
            current?.let { if (loaded == model) return@withContext it }
            freeModels()
            _state.value = State.Loading
            try {
                val started = SystemClock.elapsedRealtime()
                val threads = pinToBigCores()
                val handle = load(AsrModels.require(context, model), model, threads)
                // Fall back to 100 ms chunks if tinyasr reports no chunk size.
                val chunkMs = NativeAsrBridge.nativeChunkMs(handle).takeIf { it > 0 } ?: 100
                val ready = LoadedModel(handle, chunkMs, model.language)
                current = ready
                loaded = model
                val elapsed = SystemClock.elapsedRealtime() - started
                Log.i(
                    TAG,
                    "tinyasr v${NativeAsrBridge.nativeVersion()} loaded in $elapsed ms, $threads threads",
                )
                _state.value = State.Ready
                ready
            } catch (e: ModelsMissingException) {
                _state.value = State.NeedsModel
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "model load failed", e)
                _state.value = State.Failed(e.message ?: e.toString())
                throw e
            }
        }

    /**
     * Keep models warm across fields, but release them when the IME is destroyed. The single worker
     * won't run this until any recording has freed its session.
     */
    internal fun release() {
        executor.execute {
            if (current != null) {
                freeModels()
                _state.value = State.Idle
            }
        }
    }

    private fun freeModels() {
        val model = current ?: return
        NativeAsrBridge.nativeFree(model.handle)
        current = null
        loaded = null
    }

    private fun load(files: FileInstaller, model: VoiceModel, threads: Int): Long =
        when (model) {
            is TinyAsrModel ->
                NativeAsrBridge.nativeLoad(
                    files.path(model.asr),
                    files.path(model.vad),
                    model.para?.let(files::path),
                    threads,
                )
        }

    /**
     * Picks the cores whose cpu_capacity is within 10% of the largest (the "fastest cluster"
     * tinyasr recommends) and pins the current thread to them. Returns the thread count to give
     * tinyasr.
     */
    private fun pinToBigCores(): Int {
        val capacities =
            generateSequence(0) { it + 1 }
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
