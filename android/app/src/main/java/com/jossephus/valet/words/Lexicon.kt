package com.jossephus.valet.words

/**
 * Amharic word suggestions from the downloaded word list (tools/dictionary/dictionary.zig) plus the
 * words this user has typed. Pure, so ranking is testable.
 *
 * Words are found by their [Spelling.key], so typing አመት finds ዓመት: phonetic typing can't tell
 * which of the letters that sound alike a word uses, and the list knows which one people write.
 */
class Lexicon
private constructor(
    private val words: Array<String>,
    private val counts: IntArray,
    /** Indices of [words], sorted by key, so a prefix is one contiguous range. */
    private val byKey: IntArray,
    private val keys: Array<String>,
    private val next: Map<Int, IntArray>,
) {
    private val indexOf: Map<String, Int> by lazy {
        words.withIndex().associate { (i, w) -> w to i }
    }

    val size: Int
        get() = words.size

    /**
     * Up to [limit] words for the word being typed, best first. A word whose key equals what was
     * typed ranks first (that's the spelling fix), then completions by how common they are, boosted
     * when they often follow [previous] and when this user has typed them before.
     */
    fun suggest(typed: String, previous: String?, user: UserWords, limit: Int = 3): List<String> {
        if (typed.isEmpty()) return following(previous, user, limit)
        val key = Spelling.key(typed)
        val after = previous?.let { indexOf[it] }?.let { next[it] }?.toSet().orEmpty()
        val scored = HashMap<String, Double>()
        // The likely next words are scored even when a short prefix's cache leaves them out.
        val candidates = candidates(key) + after.filter { keyOf(it).startsWith(key) }
        for (w in candidates) {
            val word = words[w]
            var score = counts[w].toDouble()
            if (keyOf(w) == key) score *= EXACT_BOOST
            if (w in after) score *= FOLLOWS_BOOST
            score *= 1 + USER_BOOST * user.count(word)
            scored[word] = score
        }
        // Words the user typed that the list doesn't know (names, slang).
        for ((word, n) in user.withPrefix(key)) {
            if (word in scored) continue
            var score = n * USER_ONLY_WEIGHT
            if (Spelling.key(word) == key) score *= EXACT_BOOST
            scored[word] = score
        }
        return scored.entries.sortedByDescending { it.value }.take(limit).map { it.key }
    }

    /** Words that most often come after [previous], for right after a space. */
    private fun following(previous: String?, user: UserWords, limit: Int): List<String> {
        val i = previous?.let { indexOf[it] } ?: return emptyList()
        return next[i].orEmpty().map { words[it] }.sortedByDescending { user.count(it) }.take(limit)
    }

    private fun IntArray?.orEmpty() = this ?: IntArray(0)

    private val keyByWord: Array<String> by lazy {
        val out = arrayOfNulls<String>(words.size)
        for (i in byKey.indices) out[byKey[i]] = keys[i]
        @Suppress("UNCHECKED_CAST")
        out as Array<String>
    }

    private fun keyOf(word: Int) = keyByWord[word]

    /**
     * Word indices to score for [key]. One or two letters match thousands of words, so their most
     * common [SHORT_PREFIX_TOP] are worked out once and kept; longer prefixes match few enough to
     * scan.
     */
    private fun candidates(key: String): List<Int> {
        if (key.length > SHORT_PREFIX) return prefixRange(key).map { byKey[it] }
        return shortPrefixTop
            .getOrPut(key) {
                prefixRange(key)
                    .map { byKey[it] }
                    .sortedByDescending { counts[it] }
                    .take(SHORT_PREFIX_TOP)
                    .toIntArray()
            }
            .toList()
    }

    private val shortPrefixTop = HashMap<String, IntArray>()

    /** Positions in [byKey] whose key starts with [prefix]; capped so one letter stays fast. */
    private fun prefixRange(prefix: String): IntRange {
        var lo = lowerBound(prefix)
        val start = lo
        while (lo < keys.size && keys[lo].startsWith(prefix) && lo - start < MAX_SCAN) lo++
        return start until lo
    }

    private fun lowerBound(prefix: String): Int {
        var lo = 0
        var hi = keys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (keys[mid] < prefix) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        /** A different spelling of exactly what was typed beats any longer word. */
        private const val EXACT_BOOST = 50.0
        private const val FOLLOWS_BOOST = 8.0
        private const val USER_BOOST = 4.0
        /** A user-only word typed n times counts like a list word seen this often. */
        private const val USER_ONLY_WEIGHT = 2_000.0
        /** Bounds the worst keystroke: a one-letter prefix can match ~10k words. */
        private const val MAX_SCAN = 20_000
        private const val SHORT_PREFIX = 2
        private const val SHORT_PREFIX_TOP = 40

        /** Parses the word list format (see tools/dictionary/dictionary.zig). */
        fun parse(lines: Sequence<String>): Lexicon {
            val words = ArrayList<String>(100_000)
            val counts = ArrayList<Int>(100_000)
            val next = HashMap<Int, IntArray>()
            for (line in lines) {
                if (line.isEmpty() || line[0] == '#') continue
                val parts = line.split('\t')
                when (parts[0]) {
                    "w" -> {
                        words += parts[1]
                        counts += parts[2].toInt()
                    }
                    "n" ->
                        next[parts[1].toInt()] = parts[2].split(',').map { it.toInt() }.toIntArray()
                }
            }
            val keyOf = Array(words.size) { Spelling.key(words[it]) }
            val byKey = words.indices.sortedBy { keyOf[it] }.toIntArray()
            return Lexicon(
                words.toTypedArray(),
                counts.toIntArray(),
                byKey,
                Array(byKey.size) { keyOf[byKey[it]] },
                next,
            )
        }
    }
}

/**
 * The bar's three slots (Wereket board 23), always three so the best word stays in the middle: on
 * the left what was typed, as typed, when that isn't the best; the next best fill the rest; "" is
 * an empty slot. Empty list when there's nothing to suggest.
 */
fun barSlots(typed: String, ranked: List<String>): List<String> {
    val best = ranked.firstOrNull() ?: return emptyList()
    val rest = ranked.drop(1).filter { it != typed }
    val left = if (typed.isNotEmpty() && typed != best) typed else rest.getOrNull(0)
    val right = rest.firstOrNull { it != left }
    return listOf(left.orEmpty(), best, right.orEmpty())
}

/** The trailing run of Ethiopic letters in [text]: the word the cursor is in. */
fun trailingWord(text: CharSequence): String {
    var i = text.length
    while (i > 0 && text[i - 1].code in 0x1200..0x135A) i--
    return text.substring(i)
}
