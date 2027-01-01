package com.jossephus.valet.download

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FileInstallerTest {
    private val content = ByteArray(200_000) { (it * 31 % 251).toByte() }
    private val gz =
        ByteArrayOutputStream()
            .also { out -> GZIPOutputStream(out).use { it.write(content) } }
            .toByteArray()
    private val sha =
        MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
    private val spec =
        DownloadableFile(
            "test.bin",
            "https://example.invalid/test.bin.gz",
            sha,
            content.size.toLong(),
            gz.size.toLong(),
        )
    private val dir: File = Files.createTempDirectory("models").toFile()
    private val files = FileInstaller(dir)

    /** Serves [gz] from the requested offset, honouring Range like Hugging Face does. */
    private val server: (String, Long) -> Fetched = { _, from ->
        Fetched(ByteArrayInputStream(gz, from.toInt(), gz.size - from.toInt()), resumed = from > 0)
    }

    @Test
    fun downloadsVerifiesAndInstalls() {
        files.install(spec, server) {}
        assertTrue(files.isInstalled(spec))
        assertArrayEquals(content, files.target("test.bin").readBytes())
        assertFalse(File(dir, "test.bin.gz.part").exists())
    }

    @Test
    fun resumesFromAPartFile() {
        File(dir, "test.bin.gz.part").writeBytes(gz.copyOf(gz.size / 3))
        var firstRequestFrom = -1L
        files.install(
            spec,
            { url, from ->
                if (firstRequestFrom < 0) firstRequestFrom = from
                server(url, from)
            },
        ) {}
        assertEquals((gz.size / 3).toLong(), firstRequestFrom)
        assertArrayEquals(content, files.target("test.bin").readBytes())
    }

    @Test
    fun restartsWhenTheServerIgnoresRange() {
        File(dir, "test.bin.gz.part").writeBytes(gz.copyOf(gz.size / 2))
        files.install(spec, { _, _ -> Fetched(ByteArrayInputStream(gz), resumed = false) }) {}
        assertArrayEquals(content, files.target("test.bin").readBytes())
    }

    @Test
    fun rejectsACorruptDownloadAndDropsIt() {
        val corrupt = gz.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        try {
            files.install(
                spec,
                { _, _ -> Fetched(ByteArrayInputStream(corrupt), resumed = false) },
            ) {}
            fail("expected a checksum failure")
        } catch (e: IOException) {
            assertTrue(e is ChecksumException)
        }
        assertFalse(files.isInstalled(spec))
        assertFalse(File(dir, "test.bin.gz.part").exists())
    }

    @Test
    fun acceptsAFileCopiedFromAnOlderApkAfterHashingIt() {
        files.target("test.bin").writeBytes(content)
        assertTrue(files.isInstalled(spec))
        assertTrue(File(dir, "test.bin.ok").exists())
    }

    @Test
    fun rejectsAWrongFileOfTheRightSize() {
        files.target("test.bin").writeBytes(content.copyOf().also { it[0] = (it[0] + 1).toByte() })
        assertFalse(files.isInstalled(spec))
    }
}
