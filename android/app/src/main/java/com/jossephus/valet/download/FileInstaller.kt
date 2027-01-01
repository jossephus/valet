package com.jossephus.valet.download

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * One downloadable file, served gzipped from [url]. Files live side by side in one directory, so
 * [name] must mean the same bytes in every model that uses it; that lets models share files
 * (tinyasr languages all use the same VAD).
 */
data class DownloadableFile(
    val name: String,
    val url: String,
    val sha256: String,
    val bytes: Long,
    val gzBytes: Long,
)

class ChecksumException(name: String) : IOException("$name failed its checksum")

/** A response body; [resumed] means the server honoured the Range request. */
class Fetched(val body: InputStream, val resumed: Boolean)

/**
 * The on-disk side of [Downloader]: `<name>.gz.part` while downloading, then `<name>` plus a
 * `<name>.ok` marker once its checksum matched. Separate so resume and checksum handling can be
 * tested without a network.
 */
class FileInstaller(private val dir: File) {
    fun target(name: String) = File(dir, name)

    private fun marker(spec: DownloadableFile) = File(dir, "${spec.name}.ok")

    private fun part(spec: DownloadableFile) = File(dir, "${spec.name}.gz.part")

    fun partBytes(spec: DownloadableFile): Long = part(spec).length()

    fun allInstalled(files: List<DownloadableFile>) = files.all(::isInstalled)

    /** Path of an installed [file]. */
    fun path(file: DownloadableFile): String = target(file.name).path

    /**
     * Installed means the right size and a marker for this checksum. A file of the right size
     * without a marker (copied out of an older APK) is hashed once, so upgrading from a bundled
     * build doesn't download anything.
     */
    fun isInstalled(spec: DownloadableFile): Boolean {
        val file = target(spec.name)
        if (file.length() != spec.bytes) return false
        val marker = marker(spec)
        if (marker.isFile && marker.readText() == spec.sha256) return true
        if (sha256(file) != spec.sha256) return false
        marker.writeText(spec.sha256)
        return true
    }

    /** Downloads (resuming any part file), unpacks, verifies and installs [spec]. */
    fun install(
        spec: DownloadableFile,
        fetch: (url: String, from: Long) -> Fetched,
        onProgress: (Long) -> Unit,
    ) {
        val part = part(spec)
        val have = part.length()
        // A part file at full size only needs unpacking; a request from its end would just fail.
        if (have < spec.gzBytes) {
            val fetched = fetch(spec.url, have)
            val append = fetched.resumed && have > 0
            fetched.body.use { input ->
                FileOutputStream(part, append).use { output ->
                    var written = if (append) have else 0L
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        written += n
                        onProgress(written)
                    }
                }
            }
        }
        val unpacked = File(dir, "${spec.name}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            GZIPInputStream(part.inputStream().buffered(BUFFER)).use { input ->
                unpacked.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                    }
                }
            }
        } catch (e: IOException) {
            // A truncated or garbled archive can't be resumed into shape.
            part.delete()
            unpacked.delete()
            throw ChecksumException(spec.name)
        }
        if (hex(digest.digest()) != spec.sha256) {
            part.delete()
            unpacked.delete()
            throw ChecksumException(spec.name)
        }
        val target = target(spec.name)
        target.delete()
        if (!unpacked.renameTo(target)) throw IOException("Cannot install ${spec.name}")
        marker(spec).writeText(spec.sha256)
        part.delete()
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(BUFFER).use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return hex(digest.digest())
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    private companion object {
        const val BUFFER = 1 shl 16
    }
}
