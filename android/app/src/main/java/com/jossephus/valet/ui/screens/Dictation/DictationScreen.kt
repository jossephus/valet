package com.jossephus.valet.ui.screens.Dictation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import com.jossephus.valet.R
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jossephus.valet.service.asr.AsrEngine
import com.jossephus.valet.service.asr.AsrModels
import com.jossephus.valet.service.asr.DownloadState
import com.jossephus.valet.service.asr.VoiceModel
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
 * Home, after onboarding: a field to try the keyboard, a live recognition test
 * and its transcript, and the voice model. Setup only comes back as a banner
 * when Valet is turned off or another keyboard is picked. Laid out as on the
 * Wereket board ("Valet — Amharic keyboard", 14 · Home and 15 · needs attention).
 */
@Composable
fun DictationScreen(
    viewModel: DictationViewModel,
    onMic: () -> Unit,
    onEnableKeyboard: () -> Unit,
    onPickKeyboard: () -> Unit,
    onChangeModel: () -> Unit,
    onSettings: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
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

        TryField(Modifier.padding(top = 28.dp))

        TalkCard(
            listening = state.listening,
            stopping = state.stopping,
            stopOnEndOfUtterance = state.stopOnEndOfUtterance,
            onMic = { if (models == DownloadState.Installed) onMic() else viewModel.downloadModels() },
            onToggleStop = { viewModel.setStopOnEndOfUtterance(!state.stopOnEndOfUtterance) },
            modifier = Modifier.padding(top = 28.dp),
        )

        Row(Modifier.fillMaxWidth().padding(top = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("TRANSCRIPT")
            Spacer(Modifier.weight(1f))
            Label("Clear", 13.sp, colors.accent, FontWeight.SemiBold, Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = viewModel::clear).padding(6.dp))
        }
        BasicText(
            buildAnnotatedString {
                append(state.committed)
                withStyle(SpanStyle(color = colors.textMuted, textDecoration = TextDecoration.Underline)) { append(state.partial) }
                if (state.committed.isEmpty() && state.partial.isEmpty()) {
                    withStyle(SpanStyle(color = colors.textMuted)) { append("Recognized text appears here.") }
                }
            },
            style = TextStyle(color = colors.text, fontSize = 22.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium),
            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(top = 8.dp),
        )
        state.stats?.let { stats ->
            Label(
                "%.1f s audio · %.0f× realtime · last push %.0f ms".format(stats.audioSeconds, stats.speedup, stats.lastPushMillis),
                13.sp,
                colors.textMuted,
            )
        }
        state.lastEou?.let { Label("end-of-turn p=%.2f at %.1f s".format(it.p, it.at), 12.sp, colors.textMuted) }
        state.error?.let { Label(it, 13.sp, colors.recording) }

        SectionLabel("VOICE MODEL", Modifier.padding(top = 28.dp, bottom = 10.dp))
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
                else -> Row(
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

@Composable
private fun TryField(modifier: Modifier) {
    val colors = ValetTheme.colors
    var scratch by remember { mutableStateOf("") }
    BasicTextField(
        value = scratch,
        onValueChange = { scratch = it },
        textStyle = TextStyle(color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Medium),
        cursorBrush = SolidColor(colors.accent),
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp))
            .background(colors.background).padding(horizontal = 18.dp, vertical = 16.dp),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (scratch.isEmpty()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Label("እዚህ ይሞክሩ — try it here", 17.sp, colors.textMuted, modifier = Modifier.weight(1f))
                        Label("selam → ", 13.sp, colors.textMuted, FontWeight.SemiBold)
                        Label("ሰላም", 15.sp, colors.accent, FontWeight.SemiBold)
                    }
                }
                inner()
            }
        },
    )
}

/** The evergreen card: the logo starts and stops a live recognition test. */
@Composable
private fun TalkCard(
    listening: Boolean,
    stopping: Boolean,
    stopOnEndOfUtterance: Boolean,
    onMic: () -> Unit,
    onToggleStop: () -> Unit,
    modifier: Modifier,
) {
    val colors = ValetTheme.colors
    Row(
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(colors.accent).padding(22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(72.dp).clip(CircleShape).background(Color.White).clickable(enabled = !stopping, onClick = onMic),
        ) {
            if (listening) Label("■", 26.sp, colors.recording) else Logo(40.dp, colors.accent)
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Label(
                when {
                    stopping -> "Finishing…"
                    listening -> "Listening.\nSpeak Amharic."
                    else -> "Tap to talk.\nTest it here."
                },
                19.sp,
                colors.onAccent,
                FontWeight.ExtraBold,
            )
            Row(
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onToggleStop),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Switch(stopOnEndOfUtterance)
                Label("Stop at end of sentence", 13.sp, colors.onAccent.copy(alpha = 0.85f))
            }
        }
    }
}

@Composable
private fun Switch(on: Boolean) {
    val track = Color.White.copy(alpha = if (on) 0.55f else 0.3f)
    Box(
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
        modifier = Modifier.width(30.dp).height(18.dp).clip(RoundedCornerShape(50)).background(track).padding(2.dp),
    ) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(Color.White))
    }
}

