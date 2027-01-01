package com.jossephus.valet.service.words

/**
 * Amharic letters that sound the same. Phonetic typing (and many people) can't tell ሀ from ሐ or ኀ,
 * ሰ from ሠ, አ from ዐ, or ጸ from ፀ; and for the h and glottal letters the 1st and 4th orders (ሀ/ሃ,
 * አ/ኣ) sound alike too. [key] folds those together so a word can be looked up however it was typed.
 */
object Spelling {
    private const val ETHIOPIC_START = 0x1200
    private const val ETHIOPIC_END = 0x135A

    /**
     * The base (1st order) of each look-alike family, mapped to the one phonetic typing produces.
     */
    private val SAME_SOUND =
        mapOf(
            0x1210 to 0x1200, // ሐ → ሀ
            0x1280 to 0x1200, // ኀ → ሀ
            0x1220 to 0x1230, // ሠ → ሰ
            0x12D0 to 0x12A0, // ዐ → አ
            0x1340 to 0x1338, // ፀ → ጸ
        )

    /** Families whose 4th order (-a) sounds like the 1st: ሀ ሃ, አ ኣ. */
    private val FOURTH_IS_FIRST = setOf(0x1200, 0x12A0)

    fun key(word: String): String {
        val out = StringBuilder(word.length)
        for (ch in word) {
            val cp = ch.code
            if (cp !in ETHIOPIC_START..ETHIOPIC_END) {
                out.append(ch)
                continue
            }
            val offset = (cp - ETHIOPIC_START) % 8
            var base = cp - offset
            base = SAME_SOUND[base] ?: base
            val order = if (offset == 3 && base in FOURTH_IS_FIRST) 0 else offset
            out.append((base + order).toChar())
        }
        return out.toString()
    }
}
