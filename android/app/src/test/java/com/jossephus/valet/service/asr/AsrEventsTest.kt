package com.jossephus.valet.service.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AsrEventsTest {
    @Test
    fun parsesEveryEventType() {
        val json =
            """[{"type":"commit","words":[{"text":"ሰላም","start":0.52,"end":0.9}]},""" +
                """{"type":"partial","open":[{"text":"እንዴት","start":1.0,"end":1.3}],"tail":[{"text":"ነህ...","start":1.3,"end":1.6}]},""" +
                """{"type":"eou","at":3.1,"p":0.93},""" +
                """{"type":"replace","words":[{"text":"\n\n","start":0,"end":0,"join":true}]}]"""
        val events = AsrEvents.parse(json.toByteArray())
        assertEquals(AsrEvent.Commit(listOf(AsrWord("ሰላም", 0.52, 0.9))), events[0])
        assertEquals(listOf("እንዴት", "ነህ..."), (events[1] as AsrEvent.Partial).words.map { it.text })
        assertTrue((events[2] as AsrEvent.EndOfUtterance).sentenceEnded)
        assertEquals(AsrWord("\n\n", join = true), (events[3] as AsrEvent.Replace).words.single())
    }

    @Test
    fun emptyAndNullInputsGiveNoEvents() {
        assertEquals(emptyList<AsrEvent>(), AsrEvents.parse(null as ByteArray?))
        assertEquals(emptyList<AsrEvent>(), AsrEvents.parse("[]"))
    }

    @Test
    fun joinSpacesWordsButHonorsJoinAndLineBreaks() {
        val words = listOf(AsrWord("ሰላም"), AsrWord(","), AsrWord("\n", join = true), AsrWord("ዓለም"))
        assertEquals("ሰላም ,\nዓለም", AsrText.join(words))
        assertEquals(" ሰላም", AsrText.join(listOf(AsrWord("ሰላም")), precededBy = "ኧ"))
        assertEquals("ሰላም", AsrText.join(listOf(AsrWord("ሰላም")), precededBy = "ኧ "))
    }
}
