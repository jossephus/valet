package com.jossephus.valet.service.ime

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Saves [ClipboardHistory] in app-private storage so pinned clips survive the keyboard process
 * being killed. Never leaves the phone.
 */
class ClipboardStore(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences("clipboard", Context.MODE_PRIVATE)

    fun load(): List<Clip> =
        runCatching {
                val array = JSONArray(prefs.getString(KEY, "[]"))
                (0 until array.length()).map { i ->
                    val o = array.getJSONObject(i)
                    Clip(o.getString("text"), o.getLong("at"), o.optBoolean("pinned"))
                }
            }
            .getOrDefault(emptyList())

    fun save(clips: List<Clip>) {
        val array = JSONArray()
        clips.forEach {
            array.put(JSONObject().put("text", it.text).put("at", it.at).put("pinned", it.pinned))
        }
        prefs.edit { putString(KEY, array.toString()) }
    }

    fun clear() = prefs.edit { remove(KEY) }

    private companion object {
        const val KEY = "clips"
    }
}
