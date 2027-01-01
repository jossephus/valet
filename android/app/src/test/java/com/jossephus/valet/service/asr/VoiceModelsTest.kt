package com.jossephus.valet.service.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceModelsTest {
    @Test
    fun idsAreUnique() {
        val ids = VoiceModels.ALL.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    /** Files share one directory, so one name must always mean the same bytes. */
    @Test
    fun aFileNameAlwaysMeansTheSameFile() {
        VoiceModels.ALL.flatMap { it.files }
            .groupBy { it.name }
            .forEach { (name, files) ->
                assertEquals("$name differs between models", 1, files.toSet().size)
            }
    }

    @Test
    fun everyFileIsPinned() {
        for (file in VoiceModels.ALL.flatMap { it.files }) {
            assertTrue(file.name, file.sha256.matches(Regex("[0-9a-f]{64}")))
            assertTrue(file.name, file.url.startsWith("https://") && "/resolve/main/" !in file.url)
            assertTrue(file.name, file.bytes > 0 && file.gzBytes > 0)
        }
    }

    @Test
    fun defaultIsInTheCatalog() {
        assertEquals(VoiceModels.DEFAULT, VoiceModels.byId(VoiceModels.DEFAULT.id))
    }
}
