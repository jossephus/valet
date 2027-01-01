package com.jossephus.valet.download

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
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

sealed interface DownloadState {
    /** Not checked yet (first launch of the process). */
    data object Unknown : DownloadState

    data object Missing : DownloadState

    data class Downloading(val done: Long, val total: Long) : DownloadState

    data object Installed : DownloadState

    /** The download stopped; [done] bytes are kept and the next try resumes. */
    data class Failed(val message: String, val done: Long, val total: Long) : DownloadState
}

/**
 * Downloads a set of [DownloadableFile]s into `filesDir/<dirName>` and tracks it as a
 * [DownloadState]: the voice model and the word list both use one. Resume and checksums live in
 * [FileInstaller].
 */
class Downloader(private val dirName: String) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private val _state = MutableStateFlow<DownloadState>(DownloadState.Unknown)
    val state: StateFlow<DownloadState> = _state.asStateFlow()

    fun files(context: Context) =
        FileInstaller(File(context.applicationContext.filesDir, dirName).apply { mkdirs() })

    fun isInstalled(context: Context, files: List<DownloadableFile>) =
        files(context).allInstalled(files)

    /** Updates [state] from what's on disk. Hashes files once if they predate the `.ok` markers. */
    suspend fun refresh(context: Context, files: List<DownloadableFile>) {
        val before = _state.value
        if (before is DownloadState.Downloading) return
        val installed = withContext(Dispatchers.IO) { isInstalled(context, files) }
        // A download may have started or finished while we were checking the disk.
        _state.compareAndSet(
            before,
            if (installed) DownloadState.Installed else DownloadState.Missing,
        )
    }

    /** Starts (or resumes) downloading [wanted] unless that's running or done. */
    fun download(context: Context, wanted: List<DownloadableFile>) {
        if (job?.isActive == true || _state.value == DownloadState.Installed) return
        val files = files(context)
        job =
            scope.launch {
                val total = wanted.sumOf { it.gzBytes }
                try {
                    var finished = 0L
                    for (file in wanted) {
                        if (!files.isInstalled(file)) {
                            files.install(file, ::httpFetch) { partBytes ->
                                ensureActive()
                                _state.value =
                                    DownloadState.Downloading(finished + partBytes, total)
                            }
                        }
                        finished += file.gzBytes
                    }
                    _state.value = DownloadState.Installed
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val done =
                        wanted.sumOf { file ->
                            if (files.isInstalled(file)) file.gzBytes else files.partBytes(file)
                        }
                    _state.value = DownloadState.Failed(describe(e), done, total)
                }
            }
    }

    /**
     * Stops a running download (its part files stay) and forgets the state, for a new set of files.
     */
    fun reset() {
        job?.cancel()
        _state.value = DownloadState.Unknown
    }

    /** The files turned out to be gone (deleted, or never there). */
    fun markMissing() {
        if (_state.value !is DownloadState.Downloading) _state.value = DownloadState.Missing
    }

    private fun describe(e: Exception): String =
        when (e) {
            is UnknownHostException -> "No internet connection"
            is ChecksumException -> "Download was corrupted, try again"
            else -> e.message ?: e.javaClass.simpleName
        }
}

/**
 * GET [url] from byte [from]. Redirects (Hugging Face and GitHub send files from a CDN) are
 * followed by hand so the Range header survives them.
 */
internal fun httpFetch(url: String, from: Long): Fetched {
    var location = URL(url)
    repeat(MAX_REDIRECTS) {
        val connection =
            (location.openConnection() as HttpURLConnection).apply {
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
