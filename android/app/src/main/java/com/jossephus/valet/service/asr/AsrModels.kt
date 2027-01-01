package com.jossephus.valet.service.asr

import android.content.Context
import androidx.core.content.edit
import com.jossephus.valet.download.DownloadState
import com.jossephus.valet.download.DownloadableFile
import com.jossephus.valet.download.Downloader
import com.jossephus.valet.download.FileInstaller
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Downloads and tracks the picked [VoiceModel], into `filesDir/models`, instead of shipping it in
 * the APK (~44 MB that every update would otherwise re-download).
 *
 * Files from every model share the directory (see [DownloadableFile]), so switching back to a model
 * already downloaded costs nothing.
 */
object AsrModels {
    private const val PREFS = "voice"
    private const val KEY_MODEL = "model"

    private val downloader = Downloader("models")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var selection: MutableStateFlow<VoiceModel>? = null

    /** Download state of the [selected] model. */
    val state: StateFlow<DownloadState> = downloader.state

    /** Either the keyboard or the app can be first to request the saved model. */
    @Synchronized
    private fun selection(context: Context): MutableStateFlow<VoiceModel> {
        selection?.let {
            return it
        }
        val id = prefs(context).getString(KEY_MODEL, null)
        return MutableStateFlow(VoiceModels.byId(id) ?: VoiceModels.DEFAULT).also { selection = it }
    }

    fun selectedFlow(context: Context): StateFlow<VoiceModel> = selection(context).asStateFlow()

    fun selected(context: Context): VoiceModel = selection(context).value

    /**
     * Picks [model] for dictation. A download of the previous pick stops (its part files stay, so
     * picking it again resumes); [AsrEngine] swaps models on its next load.
     */
    fun select(context: Context, model: VoiceModel) {
        if (selected(context) == model) return
        downloader.reset()
        prefs(context).edit { putString(KEY_MODEL, model.id) }
        selection(context).value = model
        scope.launch { refresh(context) }
    }

    suspend fun refresh(context: Context) = downloader.refresh(context, selected(context).files)

    /** Starts (or resumes) downloading the selected model unless that's running or done. */
    fun download(context: Context) = downloader.download(context, selected(context).files)

    /** Local paths of [model]'s files; throws [ModelsMissingException] if any isn't installed. */
    @Throws(IOException::class)
    fun require(context: Context, model: VoiceModel): FileInstaller {
        val files = downloader.files(context)
        if (!files.allInstalled(model.files)) {
            if (model == selected(context)) downloader.markMissing()
            throw ModelsMissingException(model)
        }
        return files
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

class ModelsMissingException(model: VoiceModel) : IOException("${model.title} not downloaded")
