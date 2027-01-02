package com.jossephus.valet.ui.screens.Dictation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jossephus.valet.R
import com.jossephus.valet.download.DownloadState
import com.jossephus.valet.service.asr.AsrEngine
import com.jossephus.valet.service.asr.VoiceModel
import com.jossephus.valet.service.asr.VoiceModels
import com.jossephus.valet.settings.HomeTips
import com.jossephus.valet.settings.Tip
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
 * Home, after onboarding ("Playground"): a field to try the keyboard in, tips that tick off as
 * they're used, and one line for the voice model. Voice status is a chip in the header. When Valet
 * is turned off or another keyboard is picked, the setup card takes the field's place, since the
 * field would open the wrong keyboard. Laid out as on the Wereket board ("Valet — Amharic
 * keyboard", 14 · Home and 15 · needs attention).
 */
@Composable
fun DictationScreen(
    viewModel: DictationViewModel,
    onEnableKeyboard: () -> Unit,
    onPickKeyboard: () -> Unit,
    onChangeModel: () -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    val engine by viewModel.engine.collectAsStateWithLifecycle()
    val models by viewModel.models.collectAsStateWithLifecycle()
    val model by viewModel.model.collectAsStateWithLifecycle()
    val tipsDone by
        remember {
                HomeTips.load(context)
                HomeTips.done
            }
            .collectAsStateWithLifecycle()
    val keyboard = rememberKeyboardStatus()
    val colors = ValetTheme.colors
    Column(
        modifier =
            Modifier.fillMaxSize()
                .background(colors.surface)
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 20.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 24.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Logo(22.dp, colors.accent)
            Label("Valet", 15.sp, colors.text, FontWeight.Bold, Modifier.weight(1f))
            StatusChip(engineStatus(engine, models), failed = engine is AsrEngine.State.Failed)
            HeaderButton(R.drawable.ic_settings, "Settings", onSettings)
        }
        Column(Modifier.padding(horizontal = 24.dp).padding(top = 16.dp)) {
            when {
                !keyboard.enabled ->
                    Attention(
                        "Valet is turned off",
                        "Switch it on in keyboard settings",
                        "Turn on",
                        onEnableKeyboard,
                    )
                !keyboard.selected ->
                    Attention(
                        "Valet isn’t your keyboard",
                        "Another keyboard was picked",
                        "Switch",
                        onPickKeyboard,
                    )
                else -> TryField { HomeTips.markDone(context, it) }
            }
        }
        if (tipsDone.size < Tip.entries.size) {
            Tips(tipsDone, onDone = { HomeTips.markDone(context, it) })
        }
        VoiceLine(
            model,
            models,
            engine,
            onDownload = viewModel::downloadModels,
            onChange = onChangeModel,
            modifier = Modifier.padding(horizontal = 24.dp).padding(top = 20.dp),
        )
    }
}

/** The chip's word for the voice engine; the voice line below carries the details. */
private fun engineStatus(state: AsrEngine.State, models: DownloadState): String =
    when {
        // The engine only learns the files are missing when asked to load, so ask the download
        // state first.
        models is DownloadState.Downloading -> "downloading"
        // Ready can still mean the previous pick: the engine swaps models on its next load, so a
        // newly picked model that isn't downloaded yet isn't the one that's ready.
        state is AsrEngine.State.Ready &&
            (models == DownloadState.Installed || models == DownloadState.Unknown) -> "ready"
        state is AsrEngine.State.Failed -> "failed"
        state == AsrEngine.State.Loading -> "loading"
        models == DownloadState.Installed || models == DownloadState.Unknown -> "not loaded"
        else -> "typing only"
    }

@Composable
private fun StatusChip(text: String, failed: Boolean) {
    val colors = ValetTheme.colors
    Row(
        modifier =
            Modifier.clip(RoundedCornerShape(50))
                .background(colors.background)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(7.dp)
                .clip(CircleShape)
                .background(if (failed) colors.recording else colors.accent)
        )
        Label(text, 12.sp, colors.textMuted, FontWeight.SemiBold)
    }
}

/** A 36dp round icon inside a 48dp touch target, the minimum Android asks for. */
@Composable
private fun HeaderButton(icon: Int, description: String, onClick: () -> Unit) {
    val colors = ValetTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.size(48.dp)
                .clip(CircleShape)
                .clickable(onClickLabel = description, onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(36.dp).clip(CircleShape).background(colors.background),
        ) {
            Image(
                painter = painterResource(icon),
                contentDescription = description,
                colorFilter = ColorFilter.tint(colors.text),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * The scratch field. Focusing it opens the current keyboard, which is Valet whenever this shows.
 * What lands in it ticks the tips it proves: ሰላም for phonetic typing, ፡ or ፤ for long-press
 * punctuation. Talking can't be told apart from typing here, so that tip is only ticked by hand.
 */
@Composable
private fun TryField(onTipUsed: (Tip) -> Unit) {
    val colors = ValetTheme.colors
    var text by rememberSaveable { mutableStateOf("") }
    BasicTextField(
        value = text,
        onValueChange = {
            text = it
            if ("ሰላም" in it) onTipUsed(Tip.Phonetic)
            if ('፡' in it || '፤' in it) onTipUsed(Tip.Punctuation)
        },
        textStyle =
            TextStyle(
                color = colors.text,
                fontSize = 20.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Medium,
            ),
        cursorBrush = SolidColor(colors.accent),
        modifier =
            Modifier.fillMaxWidth()
                .heightIn(min = 120.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.background)
                .padding(horizontal = 18.dp, vertical = 16.dp),
        decorationBox = { inner ->
            Box {
                if (text.isEmpty())
                    Label("Try typing here…", 20.sp, colors.textMuted, FontWeight.Medium)
                inner()
            }
        },
    )
}

/** Shown only while setup is undone: what's wrong and the one button that fixes it. */
@Composable
private fun Attention(title: String, hint: String, action: String, onAction: () -> Unit) {
    val colors = ValetTheme.colors
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .heightIn(min = 120.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.accentTint)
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

/** A swipeable row of tip cards. A ticked card stays, greened, until all three are done. */
@Composable
private fun Tips(done: Set<Tip>, onDone: (Tip) -> Unit) {
    Column(Modifier.padding(top = 28.dp)) {
        Row(
            modifier = Modifier.padding(start = 24.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionLabel("TIPS")
            Label("swipe for more", 12.sp, ValetTheme.colors.textMuted)
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(Tip.entries) { tip -> TipCard(tip, tip in done) { onDone(tip) } }
        }
    }
}

@Composable
private fun TipCard(tip: Tip, done: Boolean, onDismiss: () -> Unit) {
    val colors = ValetTheme.colors
    Box(
        // One fixed height so the row reads as a set; the punctuation tip has two lines.
        Modifier.size(width = 176.dp, height = 112.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (done) colors.accentTint else colors.background)
    ) {
        Column(
            modifier = Modifier.padding(start = 16.dp, end = 40.dp, top = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Label(tipTitle(tip), 13.sp, colors.text, FontWeight.SemiBold)
            TipBody(tip)
        }
        // 48dp so the small ✕ is still easy to hit; it overlaps the card's padding, not its text.
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.align(Alignment.TopEnd)
                    .size(48.dp)
                    .clickable(enabled = !done, onClickLabel = "Dismiss tip", onClick = onDismiss),
        ) {
            if (done) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(20.dp).clip(CircleShape).background(colors.accent),
                ) {
                    Label("✓", 12.sp, colors.onAccent, FontWeight.Bold)
                }
            } else {
                Label("✕", 13.sp, colors.textMuted)
            }
        }
    }
}

private fun tipTitle(tip: Tip) =
    when (tip) {
        Tip.Phonetic -> "Type how it sounds"
        Tip.Punctuation -> "Ethiopic punctuation"
        Tip.Talk -> "Talk instead"
    }

@Composable
private fun TipBody(tip: Tip) {
    val colors = ValetTheme.colors
    when (tip) {
        Tip.Phonetic -> TipExample("selam →", "ሰላም")
        // These are the long-presses on the keyboard's bottom row (KeyGrid's BottomRow).
        Tip.Punctuation ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TipExample("Hold ። for", "፡")
                TipExample("Hold ፣ for", "፤")
            }
        Tip.Talk ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Label("Tap", 14.sp, colors.textMuted)
                Logo(16.dp, colors.accent)
                Label("to talk", 14.sp, colors.textMuted)
            }
    }
}

@Composable
private fun TipExample(lead: String, result: String) {
    val colors = ValetTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Label(lead, 14.sp, colors.textMuted)
        Label(result, 17.sp, colors.accent, FontWeight.SemiBold)
    }
}

/**
 * The picked model in one line: ✓ once installed, progress while downloading, and on failure the
 * reason and a Retry that resumes. "Change" goes to the model picker.
 */
@Composable
private fun VoiceLine(
    model: VoiceModel,
    state: DownloadState,
    engine: AsrEngine.State,
    onDownload: () -> Unit,
    onChange: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ValetTheme.colors
    val total = model.downloadBytes
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Label("Voice:", 14.sp, colors.textMuted)
            val installed = state == DownloadState.Installed
            Label(
                if (installed) "${model.languageName} ✓" else model.languageName,
                14.sp,
                colors.text,
                FontWeight.SemiBold,
            )
            val detail =
                when (state) {
                    DownloadState.Installed -> null
                    is DownloadState.Downloading -> "· ${mb(state.done)} of ${mb(total)}"
                    is DownloadState.Failed -> "· ${state.message}"
                    else -> "· ${mb(total)}"
                }
            if (detail != null)
                Label(
                    detail,
                    14.sp,
                    if (state is DownloadState.Failed) colors.recording else colors.textMuted,
                    modifier = Modifier.weight(1f, fill = false),
                )
            when (state) {
                DownloadState.Missing -> PillButton("Download", onDownload)
                is DownloadState.Failed -> PillButton("Retry", onDownload)
                else ->
                    if (VoiceModels.choosable) {
                        Label("·", 14.sp, colors.textMuted)
                        Label(
                            "Change",
                            14.sp,
                            colors.accent,
                            FontWeight.SemiBold,
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onChange)
                                .padding(horizontal = 4.dp, vertical = 14.dp),
                        )
                    }
            }
        }
        // The chip only says "failed"; the engine's reason goes here.
        if (engine is AsrEngine.State.Failed && state == DownloadState.Installed)
            Label("Couldn’t load: ${engine.message}", 13.sp, colors.recording)
        when (state) {
            is DownloadState.Downloading -> ProgressBar(state.fraction())
            is DownloadState.Failed ->
                if (state.done > 0) {
                    // Say the bytes are kept, so Retry doesn't look like starting over.
                    Label("${mb(state.done)} of ${mb(total)} saved", 13.sp, colors.textMuted)
                    ProgressBar(state.done.toFloat() / total)
                }
            else -> Unit
        }
    }
}
