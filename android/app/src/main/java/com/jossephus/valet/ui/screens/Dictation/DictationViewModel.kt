package com.jossephus.valet.ui.screens.Dictation

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jossephus.valet.service.asr.AsrEngine
import com.jossephus.valet.service.asr.AsrModels
import com.jossephus.valet.service.asr.DownloadState
import com.jossephus.valet.service.asr.VoiceModel
import com.jossephus.valet.settings.ValetSettings
import com.jossephus.valet.service.words.Dictionaries
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Home, Settings and the model picker: the voice model, its download, and preloading the engine for the keyboard. */
class DictationViewModel(application: Application) : AndroidViewModel(application) {
    val engine: StateFlow<AsrEngine.State> = AsrEngine.state
    val models: StateFlow<DownloadState> = AsrModels.state
    val model: StateFlow<VoiceModel> = AsrModels.selectedFlow.also { AsrModels.selected(application) }

    init {
        ValetSettings.read(application)
        // The word list is small (0.9 MB), so it's fetched without asking, like a keyboard's own dictionary.
        viewModelScope.launch {
            Dictionaries.refresh(getApplication())
            if (ValetSettings.state.value.suggestions && Dictionaries.state.value == DownloadState.Missing) {
                Dictionaries.download(getApplication())
            }
        }
        viewModelScope.launch {
            AsrModels.refresh(getApplication())
            // Load as soon as the files are there: now, or when a download finishes.
            AsrModels.state.collect { state ->
                if (state == DownloadState.Installed) runCatching { AsrEngine.ensureLoaded(getApplication()) }
            }
        }
    }

    fun downloadModels() = AsrModels.download(getApplication())

    fun selectModel(model: VoiceModel) = AsrModels.select(getApplication(), model)
}
