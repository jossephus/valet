package com.jossephus.valet.service.asr

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The model files, downloaded on first use into `filesDir/models` instead of
 * shipping in the APK (~44 MB that every update would otherwise re-download,
 * and that sat on the phone twice: once in the APK, once copied out for
 * tinyasr, which needs real paths).
 *
 * Files come gzipped from Hugging Face, pinned to [REVISION] so an upstream
 * change can't hand the app a model its native code doesn't understand. Each
 * is checked against its SHA-256 before use; a `.ok` marker records that, so
 * later launches only compare sizes.
 */
object AsrModels {
    const val ASR = "am.tzf"
    const val VAD = "silero_vad.onnx"
    const val PARA = "tinypar.tpar"

    /** TelegramMessenger/TinyASR commit the checksums below were taken from. */
    const val REVISION = "0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239"
    private const val BASE_URL = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/$REVISION/models"
    private const val DIR = "models"

    data class Spec(val name: String, val sha256: String, val bytes: Long, val gzBytes: Long) {
        val url: String get() = "$BASE_URL/$name.gz"
    }

    val SPECS: List<Spec> =
        listOf(
            Spec(ASR, "a055c0c0e7b50a5ee20f1a7185f8da096138e3f6f863abac93cb2eae8f4b59e6", 41_182_851, 36_730_123),
            Spec(VAD, "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31", 2_204_103, 1_936_861),
            Spec(PARA, "0a1d94dd4580a67ba3a38946ff66681e2640bf02e411604410a12b6103896ac9", 809_036, 714_826),
        )

    /** Compressed size of everything, for "Download (39 MB)". */
    val DOWNLOAD_BYTES: Long = SPECS.sumOf { it.gzBytes }

    sealed interface State {
        /** Not checked yet (first launch of the process). */
        data object Unknown : State

        data object Missing : State

        data class Downloading(val done: Long, val total: Long) : State

        data object Installed : State

        /** The download stopped; [done] bytes are kept and the next try resumes. */
        data class Failed(val message: String, val done: Long, val total: Long) : State
    }

    data class Paths(val asr: File, val vad: File, val para: File)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private val _state = MutableStateFlow<State>(State.Unknown)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Updates [state] from what's on disk. Hashes files once if they predate the `.ok` markers. */
    suspend fun refresh(context: Context) {
        if (_state.value is State.Downloading) return
        val installed = withContext(Dispatchers.IO) { ModelFiles(dir(context)).allInstalled(SPECS) }
        _state.value = if (installed) State.Installed else State.Missing
    }

    /** Starts (or resumes) the download unless one is running or everything is installed. */
    fun download(context: Context) {
        if (job?.isActive == true || _state.value == State.Installed) return
        val files = ModelFiles(dir(context))
        job = scope.launch {
            val total = DOWNLOAD_BYTES
            try {
                var finished = 0L
                for (spec in SPECS) {
                    if (!files.isInstalled(spec)) {
                        files.install(spec, ::httpFetch) { partBytes ->
                            ensureActive()
                            _state.value = State.Downloading(finished + partBytes, total)
                        }
                    }
                    finished += spec.gzBytes
                }
                _state.value = State.Installed
            } catch (e: Exception) {
                val done = SPECS.sumOf { spec -> if (files.isInstalled(spec)) spec.gzBytes else files.partBytes(spec) }
                _state.value = State.Failed(describe(e), done, total)
            }
        }
    }

    /** Paths to the installed models; throws [IOException] if they aren't all there. */
    @Throws(IOException::class)
    fun paths(context: Context): Paths {
        val files = ModelFiles(dir(context))
        if (!files.allInstalled(SPECS)) {
            _state.value = State.Missing
            throw ModelsMissingException()
        }
        return Paths(files.target(ASR), files.target(VAD), files.target(PARA))
    }

    private fun dir(context: Context) = File(context.applicationContext.filesDir, DIR).apply { mkdirs() }

    private fun describe(e: Exception): String =
        when (e) {
            is UnknownHostException -> "No internet connection"
            is ChecksumException -> "Download was corrupted, try again"
            else -> e.message ?: e.javaClass.simpleName
        }

    /**
     * GET [url] from byte [from]. Redirects (Hugging Face sends files from a CDN)
     * are followed by hand so the Range header survives them.
     */
    private fun httpFetch(url: String, from: Long): Fetched {
        var location = URL(url)
        repeat(MAX_REDIRECTS) {
            val connection = (location.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                if (from > 0) setRequestProperty("Range", "bytes=$from-")
            }
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> return Fetched(connection.inputStream, resumed = false)
                HttpURLConnection.HTTP_PARTIAL -> return Fetched(connection.inputStream, resumed = true)
                in 300..399 -> {
                    location = URL(location, connection.getHeaderField("Location"))
                    connection.disconnect()
                }
                else -> {
                    connection.disconnect()
                    throw IOException("Server answered HTTP $code")
                }
            }
        }
        throw IOException("Too many redirects")
    }

    private const val MAX_REDIRECTS = 5
    private const val TIMEOUT_MS = 20_000
}

class ModelsMissingException : IOException("Amharic model not downloaded")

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

    private fun marker(spec: AsrModels.Spec) = File(dir, "${spec.name}.ok")

    private fun part(spec: AsrModels.Spec) = File(dir, "${spec.name}.gz.part")

    fun partBytes(spec: AsrModels.Spec): Long = part(spec).length()

    fun allInstalled(specs: List<AsrModels.Spec>) = specs.all(::isInstalled)

    /**
     * Installed means the right size and a marker for this checksum. A file of
     * the right size without a marker (copied out of an older APK) is hashed
     * once, so upgrading from a bundled build doesn't download anything.
     */
    fun isInstalled(spec: AsrModels.Spec): Boolean {
        val file = target(spec.name)
        if (file.length() != spec.bytes) return false
        val marker = marker(spec)
        if (marker.isFile && marker.readText() == spec.sha256) return true
        if (sha256(file) != spec.sha256) return false
        marker.writeText(spec.sha256)
        return true
    }

    /** Downloads (resuming any part file), unpacks, verifies and installs [spec]. */
    fun install(spec: AsrModels.Spec, fetch: (url: String, from: Long) -> Fetched, onProgress: (Long) -> Unit) {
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
