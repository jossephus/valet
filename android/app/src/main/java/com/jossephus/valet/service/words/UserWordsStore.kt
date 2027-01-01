package com.jossephus.valet.service.words

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The main thread owns the live counts. Only immutable snapshots cross to the IO worker. */
internal object UserWordsStore {
    // A final save must outlive the input view and even a recreation of the IME service.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loaded: Deferred<UserWords>? = null
    private var writer: Job? = null
    private var dirty = false

    suspend fun load(context: Context): UserWords {
        val result =
            loaded
                ?: scope
                    .async(Dispatchers.IO) {
                        val json = prefs(context).getString(KEY, "{}")
                        runCatching {
                                val o = JSONObject(json)
                                UserWords(o.keys().asSequence().associateWith { o.getInt(it) })
                            }
                            .getOrDefault(UserWords())
                    }
                    .also { loaded = it }
        return result.await()
    }

    fun learn(context: Context, word: String) {
        scope.launch {
            val words = load(context)
            words.learn(word)
            dirty = true
            if (writer?.isActive == true) return@launch
            writer =
                scope.launch {
                    while (dirty) {
                        // Bound unsaved edits even during continuous typing.
                        delay(2000)
                        dirty = false
                        val counts = words.all.toMap()
                        withContext(Dispatchers.IO) {
                            prefs(context).edit { putString(KEY, JSONObject(counts).toString()) }
                        }
                    }
                }
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("words", Context.MODE_PRIVATE)

    private const val KEY = "counts"
}
