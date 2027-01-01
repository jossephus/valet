package com.jossephus.valet.service.asr

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

/** One recognized word. [join]: written without a space before it (also tinypar's "\n" breaks). */
@Serializable
data class AsrWord(
    val text: String,
    val start: Double = 0.0,
    val end: Double = 0.0,
    val join: Boolean = false,
)

/** Events returned by `tinyasr_session_push` / `tinyasr_session_finish`. */
sealed interface AsrEvent {
    /** Final words, appended to the transcript. */
    data class Commit(val words: List<AsrWord>) : AsrEvent

    /** Not-yet-final words; replaces the previous partial. */
    data class Partial(val open: List<AsrWord>, val tail: List<AsrWord>) : AsrEvent {
        val words: List<AsrWord>
            get() = open + tail
    }

    /** End-of-turn head at a pause; [p] > 0.5 means the sentence ended. */
    data class EndOfUtterance(val at: Double, val p: Double) : AsrEvent {
        val sentenceEnded: Boolean
            get() = p > 0.5
    }

    /** At finish (with tinypar): replaces all committed words of the session. */
    data class Replace(val words: List<AsrWord>) : AsrEvent
}

object AsrEvents {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(bytes: ByteArray?): List<AsrEvent> =
        if (bytes == null || bytes.isEmpty()) emptyList() else parse(bytes.decodeToString())

    fun parse(text: String): List<AsrEvent> {
        val array = json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
        return array.mapNotNull { element -> (element as? JsonObject)?.let(::parseEvent) }
    }

    private fun parseEvent(obj: JsonObject): AsrEvent? =
        when (obj["type"]?.jsonPrimitive?.content) {
            "commit" -> AsrEvent.Commit(words(obj, "words"))
            "partial" -> AsrEvent.Partial(words(obj, "open"), words(obj, "tail"))
            "replace" -> AsrEvent.Replace(words(obj, "words"))
            "eou" -> AsrEvent.EndOfUtterance(number(obj, "at"), number(obj, "p"))
            else -> null
        }

    private fun words(obj: JsonObject, key: String): List<AsrWord> =
        (obj[key] as? JsonArray)?.map { json.decodeFromJsonElement<AsrWord>(it) } ?: emptyList()

    private fun number(obj: JsonObject, key: String): Double =
        obj[key]?.jsonPrimitive?.doubleOrNull ?: 0.0
}

/** Joins words into display text, honoring [AsrWord.join] and tinypar's line breaks. */
object AsrText {
    /**
     * @param precededBy the text right before where the result goes, so the first word gets a
     *   separating space only when one is needed.
     */
    fun join(words: List<AsrWord>, precededBy: CharSequence = ""): String {
        val out = StringBuilder()
        var last: Char? = precededBy.lastOrNull()
        for (word in words) {
            if (word.text.isEmpty()) continue
            if (needsSpace(last, word)) out.append(' ')
            out.append(word.text)
            last = word.text.last()
        }
        return out.toString()
    }

    private fun needsSpace(last: Char?, word: AsrWord): Boolean =
        last != null && !last.isWhitespace() && !word.join && !word.text.first().isWhitespace()
}
