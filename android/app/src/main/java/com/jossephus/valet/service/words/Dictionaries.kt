package com.jossephus.valet.service.words

import android.content.Context
import com.jossephus.valet.service.asr.DownloadState
import com.jossephus.valet.service.asr.Downloader
import com.jossephus.valet.service.asr.ModelFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The Amharic word list for suggestions, downloaded on first use (0.9 MB)
 * rather than shipped in the APK. Built by tools/dictionary/build.py from the
 * AfriBERTa corpus (Apache-2.0); the checksum pins that exact build.
 */
object Dictionaries {
    val AMHARIC = ModelFile(
        name = "am-words-1.txt",
        url = "https://github.com/jossephus/valet/releases/download/words-am-1/am-words-1.txt.gz",
        sha256 = "1bf1af0dde82279ba99e32d56016826b3e1cb62eacf03c3ab3e3d980e7cf6c85",
        bytes = 2_957_225,
        gzBytes = 903_388,
    )
    private val FILES = listOf(AMHARIC)

    private val downloader = Downloader("words")
    val state: StateFlow<DownloadState> = downloader.state

    private val loading = Mutex()
    @Volatile private var lexicon: Lexicon? = null

    suspend fun refresh(context: Context) = downloader.refresh(context, FILES)

    fun download(context: Context) = downloader.download(context, FILES)

    /** The parsed list, or null while it isn't downloaded. Parsing takes a moment, so it's done once. */
    suspend fun lexicon(context: Context): Lexicon? {
        lexicon?.let { return it }
        return loading.withLock {
            lexicon ?: withContext(Dispatchers.Default) {
                val files = downloader.files(context)
                if (!files.isInstalled(AMHARIC)) return@withContext null
                files.target(AMHARIC.name).bufferedReader().useLines { Lexicon.parse(it) }
            }?.also { lexicon = it }
        }
    }
}
