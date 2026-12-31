package com.jossephus.valet.service.asr

import android.content.Context
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Downloads and tracks the picked [VoiceModel], into `filesDir/models`,
 * instead of shipping it in the APK (~44 MB that every update would otherwise
 * re-download).
 *
 * Files from every model share the directory (see [ModelFile]), so switching
 * back to a model already downloaded costs nothing.
 */
object AsrModels {
    private const val PREFS = "voice"
    private const val KEY_MODEL = "model"

    private val downloader = Downloader("models")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _selected = MutableStateFlow(VoiceModels.DEFAULT)
    @Volatile private var selectionRead = false

    /** Download state of the [selected] model. */
    val state: StateFlow<DownloadState> = downloader.state

    /** The picked model; read [selected] (with a context) first so the saved pick is loaded. */
    val selectedFlow: StateFlow<VoiceModel> = _selected.asStateFlow()

    /** The model the user picked, or [VoiceModels.DEFAULT]. */
    fun selected(context: Context): VoiceModel {
        if (!selectionRead) {
            val id = prefs(context).getString(KEY_MODEL, null)
            VoiceModels.byId(id)?.let { _selected.value = it }
            selectionRead = true
        }
        return _selected.value
    }

    /**
     * Picks [model] for dictation. A download of the previous pick stops (its
     * part files stay, so picking it again resumes); [AsrEngine] swaps models
     * on its next load.
     */
    fun select(context: Context, model: VoiceModel) {
        if (selected(context) == model) return
        downloader.reset()
        prefs(context).edit().putString(KEY_MODEL, model.id).apply()
        _selected.value = model
        scope.launch { refresh(context) }
    }

    fun isInstalled(context: Context, model: VoiceModel) = downloader.isInstalled(context, model.files)

    suspend fun refresh(context: Context) = downloader.refresh(context, selected(context).files)

    /** Starts (or resumes) downloading the selected model unless that's running or done. */
    fun download(context: Context) = downloader.download(context, selected(context).files)

    /** Local paths of [model]'s files; throws [ModelsMissingException] if any isn't installed. */
    @Throws(IOException::class)
    fun require(context: Context, model: VoiceModel): ModelFiles {
        val files = downloader.files(context)
        if (!files.allInstalled(model.files)) {
            if (model == _selected.value) downloader.markMissing()
            throw ModelsMissingException(model)
        }
        return files
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

class ModelsMissingException(model: VoiceModel) : IOException("${model.title} not downloaded")

class ChecksumException(name: String) : IOException("$name failed its checksum")

/** A response body; [resumed] means the server honoured the Range request. */
class Fetched(val body: InputStream, val resumed: Boolean)

/**
 * The on-disk side of [AsrModels]: `<name>.gz.part` while downloading, then
 * `<name>` plus a `<name>.ok` marker once its checksum matched. Separate so
 * resume and checksum handling can be tested without a network.
 */
class ModelFiles(private val dir: File) {
    fun target(name: String) = File(dir, name)

    private fun marker(spec: ModelFile) = File(dir, "${spec.name}.ok")

    private fun part(spec: ModelFile) = File(dir, "${spec.name}.gz.part")

    fun partBytes(spec: ModelFile): Long = part(spec).length()

    fun allInstalled(files: List<ModelFile>) = files.all(::isInstalled)

    /** Path of an installed [file]. */
    fun path(file: ModelFile): String = target(file.name).path

    /**
     * Installed means the right size and a marker for this checksum. A file of
     * the right size without a marker (copied out of an older APK) is hashed
     * once, so upgrading from a bundled build doesn't download anything.
     */
    fun isInstalled(spec: ModelFile): Boolean {
        val file = target(spec.name)
        if (file.length() != spec.bytes) return false
        val marker = marker(spec)
        if (marker.isFile && marker.readText() == spec.sha256) return true
        if (sha256(file) != spec.sha256) return false
        marker.writeText(spec.sha256)
        return true
    }

    /** Downloads (resuming any part file), unpacks, verifies and installs [spec]. */
    fun install(spec: ModelFile, fetch: (url: String, from: Long) -> Fetched, onProgress: (Long) -> Unit) {
        val part = part(spec)
        val have = part.length()
        // A part file at full size only needs unpacking; a request from its end would just fail.
        if (have < spec.gzBytes) {
            val fetched = fetch(spec.url, have)
            val append = fetched.resumed && have > 0
            fetched.body.use { input ->
                java.io.FileOutputStream(part, append).use { output ->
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
