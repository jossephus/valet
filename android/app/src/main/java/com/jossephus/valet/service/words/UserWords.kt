package com.jossephus.valet.service.words

/**
 * How often this user has typed each word, kept on the phone only. Lets [Lexicon] rank their words
 * higher and suggest ones the list lacks. Capped at [MAX] words; the least used go first.
 */
class UserWords(counts: Map<String, Int> = emptyMap()) {
    private val counts = HashMap(counts)
    private val keys = counts.keys.associateWithTo(HashMap(), Spelling::key)

    val all: Map<String, Int>
        get() = counts

    fun count(word: String): Int = counts[word] ?: 0

    fun learn(word: String) {
        if (word.length < 2) return
        counts[word] = count(word) + 1
        keys.getOrPut(word) { Spelling.key(word) }
        if (counts.size > MAX) {
            counts.entries.minByOrNull { it.value }?.let { forget(it.key) }
        }
    }

    fun forget(word: String) {
        counts.remove(word)
        keys.remove(word)
    }

    /** Words whose [Spelling.key] starts with [keyPrefix]; small, so a scan is fine. */
    fun withPrefix(keyPrefix: String): List<Pair<String, Int>> =
        keys.mapNotNull { (word, key) ->
            if (key.startsWith(keyPrefix)) word to count(word) else null
        }

    companion object {
        const val MAX = 2_000
    }
}
