package com.jossephus.valet.service.words

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject

/** Saves [UserWords] in app-private storage; never leaves the phone. */
class UserWordsStore(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences("words", Context.MODE_PRIVATE)

    fun load(): UserWords =
        runCatching {
                val o = JSONObject(prefs.getString(KEY, "{}")!!)
                UserWords(o.keys().asSequence().associateWith { o.getInt(it) })
            }
            .getOrDefault(UserWords())

    fun save(words: UserWords) {
        prefs.edit { putString(KEY, JSONObject(words.all as Map<*, *>).toString()) }
    }

    private companion object {
        const val KEY = "counts"
    }
}
