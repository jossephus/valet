package com.jossephus.valet.service.ime

import com.jossephus.valet.ui.keyboard.Ethiopic

/**
 * Phonetic (Latin-letter) Amharic input: `selam` → ሰላም, `ityoPya` → ኢትዮጵያ.
 *
 * The keyboard keeps the Latin keystrokes of the word being typed and shows [transliterate] of them
 * as composing text, so later keys can still change earlier syllables (`s` → ስ, then `sh` → ሽ, then
 * `sha` → ሻ) and backspace removes one keystroke.
 *
 * Mostly SERA, the usual Ethiopic transliteration, plus the digraphs people type anyway (sh, ch,
 * ny, zh, ts, kh):
 * - Vowels after a consonant: e ä (ለ), u (ሉ), i (ሊ), a (ላ), E/ie/ee (ሌ), o (ሎ); no vowel gives the
 *   sixth order (ል). `wa` gives ሏ, and `kwa`, `gwe`… the labialized forms.
 * - On their own: a አ, e እ, u ኡ, i ኢ, E ኤ, o ኦ.
 * - Capitals for the second consonant of a pair: H ሐ, T ጠ, C ጨ, P ጰ, S ጸ, K ኸ, N ኘ, Z ዠ, Q ቐ; ^h ኀ,
 *   ^s ሠ, ^S ፀ, ` ዐ.
 * - `'` separates letters that would otherwise combine: `l'a` → ልአ.
 */
object AmharicPhonetic {
    private val CONSONANTS: Map<String, Char> =
        mapOf(
            "h" to 'ሀ',
            "l" to 'ለ',
            "H" to 'ሐ',
            "m" to 'መ',
            "^s" to 'ሠ',
            "r" to 'ረ',
            "s" to 'ሰ',
            "sh" to 'ሸ',
            "x" to 'ሸ',
            "q" to 'ቀ',
            "Q" to 'ቐ',
            "b" to 'በ',
            "v" to 'ቨ',
            "t" to 'ተ',
            "c" to 'ቸ',
            "ch" to 'ቸ',
            "^h" to 'ኀ',
            "n" to 'ነ',
            "N" to 'ኘ',
            "ny" to 'ኘ',
            "k" to 'ከ',
            "K" to 'ኸ',
            "kh" to 'ኸ',
            "w" to 'ወ',
            "`" to 'ዐ',
            "z" to 'ዘ',
            "Z" to 'ዠ',
            "zh" to 'ዠ',
            "y" to 'የ',
            "d" to 'ደ',
            "j" to 'ጀ',
            "g" to 'ገ',
            "T" to 'ጠ',
            "C" to 'ጨ',
            "P" to 'ጰ',
            "S" to 'ጸ',
            "ts" to 'ጸ',
            "^S" to 'ፀ',
            "f" to 'ፈ',
            "p" to 'ፐ',
        )

    /** Vowel spellings, longest first so `ie` wins over `i`. */
    private val VOWELS: List<Pair<String, Int>> =
        listOf(
            "ie" to Ethiopic.FIFTH,
            "ee" to Ethiopic.FIFTH,
            "E" to Ethiopic.FIFTH,
            "e" to Ethiopic.FIRST,
            "u" to Ethiopic.SECOND,
            "U" to Ethiopic.SECOND,
            "i" to Ethiopic.THIRD,
            "I" to Ethiopic.THIRD,
            "a" to Ethiopic.FOURTH,
            "A" to Ethiopic.FOURTH,
            "o" to Ethiopic.SEVENTH,
            "O" to Ethiopic.SEVENTH,
        )

    /**
     * Order of the አ syllable a vowel typed on its own maps to. Amharic spells word-initial "a"
     * with አ (first order), not ኣ, and "e" with እ.
     */
    private fun standaloneOrder(order: Int): Int =
        when (order) {
            Ethiopic.FIRST -> Ethiopic.SIXTH
            Ethiopic.FOURTH -> Ethiopic.FIRST
            else -> order
        }

    private const val SEPARATOR = '\''

    /**
     * Whether [text] belongs in the word being composed. `'` only does mid-word, as a separator.
     */
    fun accepts(text: String, midWord: Boolean): Boolean {
        if (text.length != 1) return false
        val c = text[0]
        return c in 'a'..'z' || c in 'A'..'Z' || c == '`' || c == '^' || (c == SEPARATOR && midWord)
    }

    fun transliterate(latin: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < latin.length) {
            if (latin[i] == SEPARATOR) {
                i++
                continue
            }
            val consonant = matchConsonant(latin, i)
            if (consonant != null) {
                i = appendSyllable(out, consonant.first, latin, i + consonant.second)
                continue
            }
            val vowel = matchVowel(latin, i)
            if (vowel != null) {
                out.append(Ethiopic.syllable('አ', standaloneOrder(vowel.first)))
                i += vowel.second
                continue
            }
            out.append(latin[i])
            i++
        }
        return out.toString()
    }

    /**
     * Appends [base] with whatever vowel (and w-) follows at [start]; returns where parsing
     * resumes.
     */
    private fun appendSyllable(out: StringBuilder, base: Char, latin: String, start: Int): Int {
        if (latin.getOrNull(start) == 'w') {
            val vowel = matchVowel(latin, start + 1)
            val labial = vowel?.let { labialForm(base, it.first) }
            if (vowel != null && labial != null) {
                out.append(labial)
                return start + 1 + vowel.second
            }
        }
        val vowel = matchVowel(latin, start)
        out.append(Ethiopic.syllable(base, vowel?.first ?: Ethiopic.SIXTH))
        return start + (vowel?.second ?: 0)
    }

    /**
     * `Cwa` uses the "wa" slot; consonants with a full labialized block also take `Cwe`, `Cwi`,
     * `CwE`.
     */
    private fun labialForm(base: Char, order: Int): Char? =
        Ethiopic.labialized(base, order)
            ?: if (order == Ethiopic.FOURTH) Ethiopic.wa(base) else null

    /** (base syllable, keystrokes used) for the consonant at [i], digraphs first. */
    private fun matchConsonant(latin: String, i: Int): Pair<Char, Int>? {
        if (i + 1 < latin.length) {
            CONSONANTS[latin.substring(i, i + 2)]?.let {
                return it to 2
            }
        }
        val c = latin[i]
        CONSONANTS[c.toString()]?.let {
            return it to 1
        }
        // Capitals without a meaning of their own (caps lock, say) type the plain consonant.
        if (c.isUpperCase())
            CONSONANTS[c.lowercase()]?.let {
                return it to 1
            }
        return null
    }

    /** (vowel order, keystrokes used) for the vowel at [i]. */
    private fun matchVowel(latin: String, i: Int): Pair<Int, Int>? =
        VOWELS.firstOrNull { (spelling, _) -> latin.startsWith(spelling, i) }
            ?.let { (spelling, order) -> order to spelling.length }
}
