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
import com.jossephus.valet.service.asr.AsrEvent
import com.jossephus.valet.service.asr.AsrText
import com.jossephus.valet.service.asr.Dictation
import com.jossephus.valet.service.asr.DictationListener
import com.jossephus.valet.service.asr.DictationOptions
import com.jossephus.valet.service.asr.DictationStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DictationUiState(
    val listening: Boolean = false,
    val stopping: Boolean = false,
    val committed: String = "",
    val partial: String = "",
    val stats: DictationStats? = null,
    val lastEou: AsrEvent.EndOfUtterance? = null,
    val stopOnEndOfUtterance: Boolean = false,
    val error: String? = null,
)

/** Drives the in-app test screen: same engine as the keyboard, text kept in memory. */
class DictationViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(DictationUiState())
    val state: StateFlow<DictationUiState> = _state.asStateFlow()
    val engine: StateFlow<AsrEngine.State> = AsrEngine.state
    val models: StateFlow<DownloadState> = AsrModels.state
    val model: StateFlow<VoiceModel> = AsrModels.selectedFlow.also { AsrModels.selected(application) }
    private var dictation: Dictation? = null

    init {
        _state.update { it.copy(stopOnEndOfUtterance = ValetSettings.read(application).stopOnTap) }
        // Follow changes made on the Settings screen.
        viewModelScope.launch {
            ValetSettings.state.collect { settings -> _state.update { it.copy(stopOnEndOfUtterance = settings.stopOnTap) } }
        }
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

    fun toggle() {
        if (models.value != DownloadState.Installed) return
        val current = dictation
        if (current != null) {
            current.stop()
            _state.update { it.copy(stopping = true) }
            return
        }
        _state.update { it.copy(listening = true, stopping = false, partial = "", error = null, stats = null, lastEou = null) }
        val options = DictationOptions(stopOnEndOfUtterance = _state.value.stopOnEndOfUtterance)
        dictation = AsrEngine.startDictation(getApplication(), viewModelScope, options, Listener())
    }

    /** The talk card's switch is the same setting as a tap on the keyboard's logo. */
    fun setStopOnEndOfUtterance(enabled: Boolean) {
        ValetSettings.update(getApplication()) { it.copy(stopOnTap = enabled) }
        _state.update { it.copy(stopOnEndOfUtterance = enabled) }
    }

    fun clear() = _state.update { it.copy(committed = "", partial = "", stats = null, lastEou = null) }

    override fun onCleared() {
        dictation?.stop()
    }

    private inner class Listener : DictationListener {
        override fun onEvents(events: List<AsrEvent>, stats: DictationStats) {
            _state.update { state ->
                var committed = state.committed
                var partial = state.partial
                var eou = state.lastEou
                for (event in events) {
                    when (event) {
                        is AsrEvent.Commit -> {
                            committed += AsrText.join(event.words, committed)
                            partial = ""
                        }
                        is AsrEvent.Partial -> partial = AsrText.join(event.words, committed)
                        is AsrEvent.Replace -> committed = AsrText.join(event.words)
                        is AsrEvent.EndOfUtterance -> eou = event
                    }
                }
                state.copy(committed = committed, partial = partial, stats = stats, lastEou = eou)
            }
        }

        override fun onFinished(error: String?) {
            dictation = null
            _state.update {
                it.copy(listening = false, stopping = false, committed = it.committed + it.partial, partial = "", error = error)
            }
        }
    }
}
