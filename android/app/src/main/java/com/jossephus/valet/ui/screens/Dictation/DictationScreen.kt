package com.jossephus.valet.ui.screens.Dictation

import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jossephus.valet.R
import com.jossephus.valet.service.asr.AsrEngine
import com.jossephus.valet.service.asr.AsrModels
import com.jossephus.valet.ui.theme.ValetTheme
import kotlinx.coroutines.delay

/**
 * The app's one screen: keyboard setup, a field to try the keyboard, a live
 * recognition test and its transcript. Laid out as on the Wereket board
 * ("Valet — Amharic keyboard", 01 · Home).
 */
@Composable
fun DictationScreen(
    viewModel: DictationViewModel,
    onMic: () -> Unit,
    onEnableKeyboard: () -> Unit,
    onPickKeyboard: () -> Unit,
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
            Label("Valet", 15.sp, colors.text, FontWeight.Bold)
        }
        Row(
            modifier = Modifier.padding(top = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (engine is AsrEngine.State.Failed) colors.recording else colors.accent))
            Label(engineLine(engine, models), 13.sp, colors.textMuted)
        }
        if (models != AsrModels.State.Installed && models != AsrModels.State.Unknown) {
            ModelCard(models, model.downloadBytes, onDownload = viewModel::downloadModels, modifier = Modifier.padding(top = 20.dp))
        }

        SectionLabel("SET UP", Modifier.padding(top = 32.dp, bottom = 4.dp))
        Step(1, "Enable Valet", "Settings → Keyboards", done = keyboard.enabled, action = "Enable", onAction = onEnableKeyboard)
        Step(2, "Switch to Valet", "Pick it as your keyboard", done = keyboard.selected, action = "Switch", onAction = onPickKeyboard)
        TryField(Modifier.padding(top = 18.dp))

        TalkCard(
            listening = state.listening,
            stopping = state.stopping,
            stopOnEndOfUtterance = state.stopOnEndOfUtterance,
            onMic = { if (models == AsrModels.State.Installed) onMic() else viewModel.downloadModels() },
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
    }
}

private data class KeyboardStatus(val enabled: Boolean, val selected: Boolean)

/**
 * Whether Valet is enabled and selected. Re-read every second: the keyboard
 * picker is a dialog over this activity, so there is no resume to hook into.
 */
@Composable
private fun rememberKeyboardStatus(): KeyboardStatus {
    val context = LocalContext.current
    var status by remember { mutableStateOf(readKeyboardStatus(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            status = readKeyboardStatus(context)
        }
    }
    return status
}

private fun readKeyboardStatus(context: Context): KeyboardStatus {
    val imm = context.getSystemService(InputMethodManager::class.java)
    val enabled = imm.enabledInputMethodList.any { it.packageName == context.packageName }
    val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
    return KeyboardStatus(enabled, current.startsWith(context.packageName + "/"))
}

private fun engineLine(state: AsrEngine.State, models: AsrModels.State): String =
    when (state) {
        // The engine only learns the files are missing when asked to load, so ask the download state.
        AsrEngine.State.Idle ->
            if (models == AsrModels.State.Installed || models == AsrModels.State.Unknown) "Amharic model not loaded yet"
            else "Typing works now · voice needs a one-time download"
        AsrEngine.State.Loading -> "Loading Amharic model…"
        AsrEngine.State.NeedsModel -> "Typing works now · voice needs a one-time download"
        is AsrEngine.State.Ready -> "Amharic model ready · ${state.loadMillis} ms · works offline"
        is AsrEngine.State.Failed -> "Model failed: ${state.message}"
    }

/**
 * The one-time voice model download: size and a button, then progress, then
 * (on failure) the reason and a retry that resumes where it stopped.
 */
@Composable
private fun ModelCard(state: AsrModels.State, total: Long, onDownload: () -> Unit, modifier: Modifier) {
    val colors = ValetTheme.colors
    val (done, line) = when (state) {
        is AsrModels.State.Downloading -> state.done to "${mb(state.done)} of ${mb(total)}"
        is AsrModels.State.Failed -> state.done to state.message
        else -> 0L to "${mb(total)} · once, then works offline"
    }
    Column(
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.background).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Label("Amharic voice model", 15.sp, colors.text, FontWeight.SemiBold)
                Label(line, 13.sp, if (state is AsrModels.State.Failed) colors.recording else colors.textMuted)
                // Say the bytes are kept, so Retry doesn't look like starting over.
                if (state is AsrModels.State.Failed && done > 0) {
                    Label("${mb(done)} of ${mb(total)} saved", 13.sp, colors.textMuted)
                }
            }
            if (state !is AsrModels.State.Downloading) {
                Label(
                    if (state is AsrModels.State.Failed) "Retry" else "Download",
                    13.sp,
                    colors.onAccent,
                    FontWeight.SemiBold,
                    Modifier.clip(RoundedCornerShape(50)).background(colors.accent).clickable(onClick = onDownload)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
        if (done > 0) {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(colors.keySpecial)) {
                Box(Modifier.fillMaxWidth(done.toFloat() / total).height(4.dp).clip(RoundedCornerShape(50)).background(colors.accent))
            }
        }
    }
}

private fun mb(bytes: Long) = "%.0f MB".format(bytes / 1_000_000.0)

/** A setup row: a numbered circle (a check once done), title and hint, and an action until done. */
@Composable
private fun Step(number: Int, title: String, hint: String, done: Boolean, action: String, onAction: () -> Unit) {
    val colors = ValetTheme.colors
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val circle = Modifier.size(28.dp).clip(CircleShape)
            Box(
                contentAlignment = Alignment.Center,
                modifier = if (done) circle.background(colors.accent) else circle.border(1.5.dp, colors.text, CircleShape),
            ) {
                Label(if (done) "✓" else number.toString(), 13.sp, if (done) colors.onAccent else colors.text, FontWeight.Bold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Label(title, 15.sp, colors.text, FontWeight.SemiBold)
                Label(hint, 13.sp, colors.textMuted)
            }
            if (!done) {
                Label(
                    action,
                    13.sp,
                    colors.surface,
                    FontWeight.SemiBold,
                    Modifier.clip(RoundedCornerShape(50)).background(colors.text).clickable(onClick = onAction)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.keySpecial))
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

@Composable
private fun Logo(size: androidx.compose.ui.unit.Dp, tint: Color) {
    Image(
        painter = painterResource(R.drawable.ic_valet_logo),
        contentDescription = null,
        colorFilter = ColorFilter.tint(tint),
        modifier = Modifier.size(size),
    )
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    BasicText(
        text,
        style = TextStyle(color = ValetTheme.colors.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.08.sp * 12),
        modifier = modifier,
    )
}

@Composable
private fun Label(
    text: String,
    size: TextUnit,
    color: Color,
    weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier,
) {
    BasicText(text, style = TextStyle(color = color, fontSize = size, fontWeight = weight), modifier = modifier)
}
