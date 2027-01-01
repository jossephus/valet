package com.jossephus.valet.service.words

import android.content.Context
import com.jossephus.valet.download.DownloadState
import com.jossephus.valet.download.DownloadableFile
import com.jossephus.valet.download.Downloader
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * The Amharic word list for suggestions, downloaded on first use (0.9 MB) rather than shipped in
 * the APK. Built by tools/dictionary/build.py from the AfriBERTa corpus (Apache-2.0); the checksum
 * pins that exact build.
 */
object Dictionaries {
    val AMHARIC =
        DownloadableFile(
            name = "am-words-1.txt",
            url =
                "https://github.com/jossephus/valet/releases/download/words-am-1/am-words-1.txt.gz",
            sha256 = "1bf1af0dde82279ba99e32d56016826b3e1cb62eacf03c3ab3e3d980e7cf6c85",
            bytes = 2_957_225,
            gzBytes = 903_388,
        )
    private val FILES = listOf(AMHARIC)

    private val downloader = Downloader("words")
    val state: StateFlow<DownloadState> = downloader.state

    suspend fun refresh(context: Context) = downloader.refresh(context, FILES)

    fun download(context: Context) = downloader.download(context, FILES)

    /** The keyboard waits through downloads and manual retries while its field is active. */
    suspend fun load(context: Context): Lexicon? {
        download(context)
        state.first { it == DownloadState.Installed }
        return try {
            withContext(Dispatchers.IO) {
                downloader.files(context).target(AMHARIC.name).bufferedReader().useLines {
                    Lexicon.parse(it)
                }
            }
        } catch (_: IOException) {
            // The file disappeared after installation. Keep typing available.
            downloader.markMissing()
            null
        }
    }
}
