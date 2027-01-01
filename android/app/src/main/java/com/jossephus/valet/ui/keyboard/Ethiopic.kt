package com.jossephus.valet.ui.keyboard

/**
 * Ge'ez syllable arithmetic. Each consonant's seven vowel orders sit in one 8-codepoint block (ä u
 * i a e ə o), and many put their "wa" form in the 8th slot. Five consonants instead have a separate
 * labialized block (ቈ, ጐ…) right after their own.
 */
object Ethiopic {
    /** Vowel orders, as offsets from the first-order (ä) syllable. */
    const val FIRST = 0
    const val SECOND = 1
    const val THIRD = 2
    const val FOURTH = 3
    const val FIFTH = 4
    const val SIXTH = 5
    const val SEVENTH = 6

    /** Consonants whose 8th slot is the "wa" form (ለ → ሏ). */
    private val WA: Set<Char> = "ለሐመሠረሰሸበቨተቸነኘዘዠደጀጠጨጰጸፈፐ".toSet()

    /** Consonants with a labialized block of their own, 8 codepoints on (ቀ → ቈ). */
    private val LABIAL: Set<Char> = "ቀቐኀከኸገ".toSet()

    /** Offsets used in a labialized block: wä, wi, wa, we, wə (slot 1 is unassigned). */
    private val LABIAL_ORDERS = intArrayOf(FIRST, THIRD, FOURTH, FIFTH, SIXTH)

    fun syllable(base: Char, order: Int): Char = base + order

    /** The "wa" form of [base], or null when it has none. */
    fun wa(base: Char): Char? =
        when (base) {
            in WA -> base + 7
            in LABIAL -> base + 8 + FOURTH
            else -> null
        }

    /**
     * The labialized syllable for [order], or null if [base] has no labialized block or that order.
     */
    fun labialized(base: Char, order: Int): Char? =
        if (base in LABIAL && order in LABIAL_ORDERS) base + 8 + order else null

    /** Every form of [base] the syllable picker offers: the seven orders, then the w- forms. */
    fun forms(base: Char): List<String> {
        val orders = (FIRST..SEVENTH).map { syllable(base, it) }
        val extra =
            when (base) {
                in WA -> listOf(base + 7)
                in LABIAL -> LABIAL_ORDERS.map { base + 8 + it }
                else -> emptyList()
            }
        return (orders + extra).map(Char::toString)
    }
}
