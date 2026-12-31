package com.jossephus.valet.ui.screens.Dictation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import com.jossephus.valet.R
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jossephus.valet.service.asr.AsrEngine
import com.jossephus.valet.service.asr.DownloadState
import com.jossephus.valet.service.asr.VoiceModel
import com.jossephus.valet.service.asr.VoiceModels
import com.jossephus.valet.ui.screens.Label
import com.jossephus.valet.ui.screens.Logo
import com.jossephus.valet.ui.screens.PillButton
import com.jossephus.valet.ui.screens.ProgressBar
import com.jossephus.valet.ui.screens.SectionLabel
import com.jossephus.valet.ui.screens.fraction
import com.jossephus.valet.ui.screens.mb
import com.jossephus.valet.ui.screens.rememberKeyboardStatus
import com.jossephus.valet.ui.theme.ValetTheme

/**
 * Home, after onboarding: one field to try the keyboard in, typing or talking
 * (the keyboard's own logo key does the talking, so there's no second mic
 * here), and the voice model. Setup only comes back as a banner when Valet is
 * turned off or another keyboard is picked. Laid out as on the Wereket board
 * ("Valet — Amharic keyboard", 14 · Home and 15 · needs attention).
 */
@Composable
fun DictationScreen(
    viewModel: DictationViewModel,
    onEnableKeyboard: () -> Unit,
    onPickKeyboard: () -> Unit,
    onChangeModel: () -> Unit,
    onSettings: () -> Unit,
) {
    val engine by viewModel.engine.collectAsStateWithLifecycle()
    val models by viewModel.models.collectAsStateWithLifecycle()
    val model by viewModel.model.collectAsStateWithLifecycle()
    val keyboard = rememberKeyboardStatus()
    val colors = ValetTheme.colors
    Column(
        modifier = Modifier.fillMaxSize().background(colors.surface).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Logo(22.dp, colors.accent)
            Label("Valet", 15.sp, colors.text, FontWeight.Bold, Modifier.weight(1f))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(36.dp).clip(CircleShape).background(colors.background).clickable(onClick = onSettings),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_settings),
                    contentDescription = "Settings",
                    colorFilter = ColorFilter.tint(colors.text),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Row(
            modifier = Modifier.padding(top = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (engine is AsrEngine.State.Failed) colors.recording else colors.accent))
            Label(engineLine(engine, models, model), 13.sp, colors.textMuted)
        }
        when {
            !keyboard.enabled -> Attention("Valet is turned off", "Switch it on in keyboard settings", "Turn on", onEnableKeyboard)
            !keyboard.selected -> Attention("Valet isn’t your keyboard", "Another keyboard was picked", "Switch", onPickKeyboard)
        }

        TryField(Modifier.padding(top = 24.dp))
        Hints(voiceReady = models == DownloadState.Installed, Modifier.padding(top = 14.dp, start = 4.dp))

        SectionLabel("VOICE MODEL", Modifier.padding(top = 32.dp, bottom = 10.dp))
        VoiceModelRow(model, models, onDownload = viewModel::downloadModels, onChange = onChangeModel)
    }
}

private fun engineLine(state: AsrEngine.State, models: DownloadState, model: VoiceModel): String =
    when {
        // The engine only learns the files are missing when asked to load, so ask the download state first.
        models is DownloadState.Downloading -> "Typing works now · voice is downloading"
        state is AsrEngine.State.Ready -> "${model.languageName} model ready · works offline"
        state is AsrEngine.State.Failed -> "Model failed: ${state.message}"
        state == AsrEngine.State.Loading -> "Loading ${model.languageName} model…"
        models == DownloadState.Installed || models == DownloadState.Unknown -> "${model.languageName} model not loaded yet"
        else -> "Typing works now · voice needs a one-time download"
    }

/** Shown only while setup is undone: what's wrong and the one button that fixes it. */
@Composable
private fun Attention(title: String, hint: String, action: String, onAction: () -> Unit) {
    val colors = ValetTheme.colors
    Row(
        modifier = Modifier.padding(top = 20.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.accentTint)
            .padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Label(title, 15.sp, colors.text, FontWeight.SemiBold)
            Label(hint, 13.sp, colors.textMuted)
        }
        PillButton(action, onAction)
    }
}

/**
 * The picked model and its download: size once installed, progress while
 * downloading, and on failure the reason and a Retry that resumes.
 */
@Composable
private fun VoiceModelRow(model: VoiceModel, state: DownloadState, onDownload: () -> Unit, onChange: () -> Unit) {
    val colors = ValetTheme.colors
    val total = model.downloadBytes
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.background).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Label(model.title, 15.sp, colors.text, FontWeight.SemiBold)
                when (state) {
                    DownloadState.Installed -> Label("${mb(total)} · works offline", 13.sp, colors.textMuted)
                    is DownloadState.Downloading -> Label("Downloading · ${mb(state.done)} of ${mb(total)}", 13.sp, colors.textMuted)
                    is DownloadState.Failed -> {
                        Label(state.message, 13.sp, colors.recording)
                        // Say the bytes are kept, so Retry doesn't look like starting over.
                        if (state.done > 0) Label("${mb(state.done)} of ${mb(total)} saved", 13.sp, colors.textMuted)
                    }
                    else -> Label("${mb(total)} · not downloaded yet", 13.sp, colors.textMuted)
                }
            }
            when (state) {
                DownloadState.Missing -> PillButton("Download", onDownload)
                is DownloadState.Failed -> PillButton("Retry", onDownload)
                else -> if (VoiceModels.choosable) Row(
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onChange).padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Label("Change ›", 13.sp, colors.accent, FontWeight.SemiBold)
                }
            }
        }
        when (state) {
            is DownloadState.Downloading -> ProgressBar(state.fraction())
            is DownloadState.Failed -> if (state.done > 0) ProgressBar(state.done.toFloat() / total)
            else -> Unit
        }
    }
}

/** The scratch field: the keyboard opens on it, and both typing and talking land here. */
@Composable
private fun TryField(modifier: Modifier) {
    val colors = ValetTheme.colors
    var scratch by remember { mutableStateOf("") }
    Box(modifier.fillMaxWidth()) {
        BasicTextField(
            value = scratch,
            onValueChange = { scratch = it },
            textStyle = TextStyle(color = colors.text, fontSize = 22.sp, lineHeight = 34.sp, fontWeight = FontWeight.Medium),
            cursorBrush = SolidColor(colors.accent),
            modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp).clip(RoundedCornerShape(20.dp))
                .background(colors.background).padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 44.dp),
            decorationBox = { inner ->
                Box {
                    if (scratch.isEmpty()) Label("እዚህ ይሞክሩ — try Valet here", 20.sp, colors.textMuted, FontWeight.Medium)
                    inner()
                }
            },
        )
        if (scratch.isNotEmpty()) {
            Label(
                "Clear",
                13.sp,
                colors.accent,
                FontWeight.SemiBold,
                Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(RoundedCornerShape(8.dp))
                    .clickable { scratch = "" }.padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

/** How to type and how to talk, so the field needs no buttons of its own. */
@Composable
private fun Hints(voiceReady: Boolean, modifier: Modifier) {
    val colors = ValetTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Label("Type", 13.sp, colors.text, FontWeight.SemiBold, Modifier.width(40.dp))
            Label("selam → ", 13.sp, colors.textMuted, FontWeight.SemiBold)
            Label("ሰላም", 15.sp, colors.accent, FontWeight.SemiBold)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Label("Talk", 13.sp, colors.text, FontWeight.SemiBold, Modifier.width(40.dp))
            if (voiceReady) {
                Label("tap", 13.sp, colors.textMuted)
                Logo(16.dp, colors.accent)
                Label("on the keyboard", 13.sp, colors.textMuted)
            } else {
                Label("once the voice model is downloaded", 13.sp, colors.textMuted)
            }
        }
    }
}
