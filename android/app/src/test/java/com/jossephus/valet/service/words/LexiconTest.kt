package com.jossephus.valet.service.words

import java.io.File
import java.util.zip.GZIPInputStream
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

class LexiconTest {
    private val lexicon =
        Lexicon.parse(
            """
            # valet-dict 1 am
            w	ዓመት	900
            w	ዓመታት	500
            w	አመት	20
            w	ሥራ	800
            w	ስራ	300
            w	ሰዓት	400
            w	አዲስ	1000
            w	አበባ	700
            w	አድርጎ	50
            n	6	7,8
            """
                .trimIndent()
                .lineSequence()
        )
    private val none = UserWords()

    @Test
    fun spellingKeyFoldsSoundAlikes() {
        assertEquals(Spelling.key("አመት"), Spelling.key("ዓመት"))
        assertEquals(Spelling.key("ስራ"), Spelling.key("ሥራ"))
        assertEquals(Spelling.key("ሰኣት"), Spelling.key("ሰዓት"))
        assertEquals(Spelling.key("ሕግ"), Spelling.key("ህግ"))
        assertEquals(Spelling.key("መጽሐፍ"), Spelling.key("መጽሀፍ"))
        assertEquals("abc", Spelling.key("abc"))
    }

    @Test
    fun theCommonSpellingOfWhatWasTypedComesFirst() {
        assertEquals(listOf("ዓመት", "አመት"), lexicon.suggest("አመት", null, none))
        assertEquals("ሥራ", lexicon.suggest("ስራ", null, none).first())
    }

    @Test
    fun completesFromAPrefix() {
        assertEquals("ዓመት", lexicon.suggest("አመ", null, none).first())
    }

    @Test
    fun nextWordsAfterASpace() {
        assertEquals(listOf("አበባ", "አድርጎ"), lexicon.suggest("", "አዲስ", none))
        assertEquals(emptyList<String>(), lexicon.suggest("", "ማንም", none))
    }

    @Test
    fun followingThePreviousWordBoosts() {
        // አበባ (700) beats አዲስ (1000) right after አዲስ.
        assertEquals("አበባ", lexicon.suggest("አ", "አዲስ", none).first())
    }

    @Test
    fun learnsTheUsersWords() {
        val user = UserWords()
        // Someone who keeps choosing the rarer spelling gets it first, after enough times
        // that ignoring the bar now and then doesn't flip it.
        repeat(12) { user.learn("አመት") }
        assertEquals("አመት", lexicon.suggest("አመት", null, user).first())
        user.learn("ሰላምታ")
        assertEquals(listOf("ሰላምታ"), lexicon.suggest("ሰላ", null, user))
    }

    @Test
    fun cachedSpellingsFollowLoadedLearnedAndEvictedWords() {
        val words = UserWords((1..UserWords.MAX).associate { "ሠላም$it" to 2 })
        val key = Spelling.key("ሰላም")
        assertEquals(UserWords.MAX, words.withPrefix(key).size)
        words.learn("ሠላም")
        assertEquals(UserWords.MAX, words.withPrefix(key).size)
        words.forget("ሠላም1")
        words.learn("ሠላም")
        words.learn("ሠላም")
        assertEquals(2, words.withPrefix(key).toMap()["ሠላም"])
        assertEquals(words.all, words.withPrefix(key).toMap())
    }

    @Test
    fun barKeepsTheBestInTheMiddle() {
        assertEquals(listOf("አመት", "ዓመት", "ዓመታት"), barSlots("አመት", listOf("ዓመት", "አመት", "ዓመታት")))
        assertEquals(listOf("ሰላማዊ", "ሰላም", "ሰላምና"), barSlots("ሰላም", listOf("ሰላም", "ሰላማዊ", "ሰላምና")))
        assertEquals(listOf("", "ነው", ""), barSlots("", listOf("ነው")))
        assertEquals(emptyList<String>(), barSlots("x", emptyList()))
        assertEquals("ሰላም", trailingWord("እንዴት ነህ ሰላም"))
        assertEquals("", trailingWord("ሰላም "))
    }

    /** Against the real list when it's around: VALET_WORDS=/path/am-words-1.txt.gz */
    @Test
    fun realListSanity() {
        val path = System.getenv("VALET_WORDS") ?: ""
        assumeTrue(File(path).isFile)
        val real =
            GZIPInputStream(File(path).inputStream()).bufferedReader().useLines {
                Lexicon.parse(it.toList().asSequence())
            }
        for ((typed, prev) in
            listOf(
                "አመት" to null,
                "ስራ" to null,
                "ሰኣት" to null,
                "ህግ" to null,
                "መጽሀፍ" to null,
                "ሰላ" to null,
                "እን" to null,
                "" to "አዲስ",
                "" to "እንዴት",
            )) {
            println("${prev ?: ""} [$typed] → ${real.suggest(typed, prev, none)}")
        }
        val started = System.nanoTime()
        real.suggest("የ", null, none)
        repeat(100) { real.suggest("የ", null, none) }
        println("one-letter prefix: ${(System.nanoTime() - started) / 100 / 1000} µs per call")
    }
}
