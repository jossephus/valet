package com.jossephus.valet.ui.screens.Onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jossephus.valet.service.asr.DownloadState
import com.jossephus.valet.service.asr.VoiceModels
import com.jossephus.valet.ui.screens.Dictation.DictationViewModel
import com.jossephus.valet.ui.screens.KeyboardStatus
import com.jossephus.valet.ui.screens.Label
import com.jossephus.valet.ui.screens.Logo
import com.jossephus.valet.ui.screens.ModelList
import com.jossephus.valet.ui.screens.ProgressBar
import com.jossephus.valet.ui.screens.SectionLabel
import com.jossephus.valet.ui.screens.fraction
import com.jossephus.valet.ui.screens.mb
import com.jossephus.valet.ui.screens.rememberKeyboardStatus
import com.jossephus.valet.ui.theme.ValetTheme

/**
 * First run, in three steps (Wereket board 11–13): turn Valet on, pick a voice model, make Valet
 * the keyboard. The download starts on step 2 and runs while the user does step 3, so nobody waits
 * on a progress bar.
 *
 * Steps already done are skipped, and steps 1 and 3 move on by themselves once Android reports the
 * change, because both happen in system UI we can't hear back from.
 */
@Composable
fun OnboardingScreen(
    viewModel: DictationViewModel,
    onEnableKeyboard: () -> Unit,
    onPickKeyboard: () -> Unit,
    onDone: () -> Unit,
) {
    val keyboard = rememberKeyboardStatus()
    val models by viewModel.models.collectAsStateWithLifecycle()
    var step by rememberSaveable { mutableIntStateOf(firstStep(keyboard, models)) }

    // Keyed on the change itself, not the step, so Back to a finished step stays there.
    LaunchedEffect(keyboard.enabled) { if (keyboard.enabled && step == 1) step = 2 }
    // The download state is Unknown for a moment at launch; skip step 2 once it turns out done.
    var settled by rememberSaveable { mutableStateOf(models != DownloadState.Unknown) }
    LaunchedEffect(models) {
        if (settled || models == DownloadState.Unknown) return@LaunchedEffect
        settled = true
        if (step == 2 && (models == DownloadState.Installed || models is DownloadState.Downloading))
            step = 3
    }
    LaunchedEffect(step, keyboard.selected) { if (step == 3 && keyboard.selected) onDone() }
    BackHandler(enabled = step > 1) { step -= 1 }

    when (step) {
        1 -> EnableStep(keyboard, onEnableKeyboard)
        2 ->
            ModelStep(
                viewModel,
                onDownload = {
                    viewModel.downloadModels()
                    step = 3
                },
                onSkip = { step = 3 },
            )
        else -> SwitchStep(models, onPickKeyboard)
    }
}

private fun firstStep(keyboard: KeyboardStatus, models: DownloadState): Int =
    when {
        !keyboard.enabled -> 1
        models != DownloadState.Installed && models !is DownloadState.Downloading -> 2
        else -> 3
    }

@Composable
private fun EnableStep(keyboard: KeyboardStatus, onEnable: () -> Unit) {
    val colors = ValetTheme.colors
    Step(
        number = 1,
        title = "Turn Valet on",
        body =
            "Android asks before any keyboard can be used. Switch Valet on in the list, then come back here.",
        primary = "Open keyboard settings" to onEnable,
    ) {
        SectionLabel("ON-SCREEN KEYBOARDS", Modifier.padding(start = 4.dp, bottom = 10.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.background)
        ) {
            SettingsRow("Gboard", null, on = true, highlight = false)
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.keySpecial))
            SettingsRow(
                "Valet",
                "Amharic keyboard that listens",
                on = keyboard.enabled,
                highlight = true,
            )
        }
    }
}

@Composable
private fun ModelStep(viewModel: DictationViewModel, onDownload: () -> Unit, onSkip: () -> Unit) {
    val colors = ValetTheme.colors
    val picked by viewModel.model.collectAsStateWithLifecycle()
    Step(
        number = 2,
        title = if (VoiceModels.choosable) "Pick a voice" else "Add voice typing",
        body =
            "Speech is turned into text on your phone. Download a model once and voice typing works offline.",
        primary = "Download and continue" to onDownload,
        secondary = "Skip, I’ll just type" to onSkip,
    ) {
        ModelList(VoiceModels.ALL, picked, viewModel::selectModel)
        Label(
            "It downloads while you finish setting up. Typing works without it.",
            13.sp,
            colors.textMuted,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 14.dp),
        )
    }
}

@Composable
private fun SwitchStep(models: DownloadState, onPick: () -> Unit) {
    val colors = ValetTheme.colors
    Step(
        number = 3,
        title = "Make it your keyboard",
        body =
            "Pick Valet when Android shows the keyboard list. You can switch back any time with the globe key.",
        primary = "Choose keyboard" to onPick,
        footer = { if (models is DownloadState.Downloading) DownloadLine(models) },
    ) {
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .shadow(16.dp, RoundedCornerShape(24.dp))
                    .clip(RoundedCornerShape(24.dp))
                    .background(colors.surface)
                    .padding(start = 8.dp, end = 8.dp, top = 20.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Label(
                "Choose input method",
                17.sp,
                colors.text,
                FontWeight.Bold,
                Modifier.padding(start = 16.dp, bottom = 8.dp),
            )
            PickerRow("English (US)", "Gboard", on = false)
            PickerRow("Amharic", "Valet", on = true)
        }
    }
}

@Composable
private fun DownloadLine(state: DownloadState.Downloading) {
    val colors = ValetTheme.colors
    Column(Modifier.padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Label("Voice model", 13.sp, colors.text, FontWeight.SemiBold, Modifier.weight(1f))
            Label("${mb(state.done)} of ${mb(state.total)}", 13.sp, colors.textMuted)
        }
        ProgressBar(state.fraction())
    }
}

/** Dots and "n of 3", headline, body, a centred stage, then the buttons at the bottom. */
@Composable
private fun Step(
    number: Int,
    title: String,
    body: String,
    primary: Pair<String, () -> Unit>,
    secondary: Pair<String, () -> Unit>? = null,
    footer: @Composable () -> Unit = {},
    stage: @Composable ColumnScope.() -> Unit,
) {
    val colors = ValetTheme.colors
    Column(
        Modifier.fillMaxSize()
            .background(colors.surface)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp)
    ) {
        Row(
            Modifier.padding(top = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (i in 1..3) {
                Box(
                    Modifier.width(if (i == number) 22.dp else 6.dp)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(if (i <= number) colors.accent else colors.keySpecial)
                )
            }
            Label(
                "$number of 3",
                13.sp,
                colors.textMuted,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        BasicText(
            title,
            style =
                TextStyle(
                    color = colors.text,
                    fontSize = 32.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.03).em,
                ),
            modifier = Modifier.padding(top = 36.dp),
        )
        BasicText(
            body,
            style = TextStyle(color = colors.textMuted, fontSize = 15.sp, lineHeight = 22.sp),
            modifier = Modifier.padding(top = 14.dp),
        )
        Column(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.Center,
            content = stage,
        )
        footer()
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.fillMaxWidth()
                    .height(56.dp)
                    .clip(RoundedCornerShape(50))
                    .background(colors.accent)
                    .clickable(onClick = primary.second),
        ) {
            Label(primary.first, 16.sp, colors.onAccent, FontWeight.Bold)
        }
        if (secondary != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(top = 6.dp)
                        .height(44.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = secondary.second),
            ) {
                Label(secondary.first, 14.sp, colors.textMuted, FontWeight.SemiBold)
            }
        }
        Box(Modifier.height(if (secondary != null) 18.dp else 34.dp))
    }
}

/** A row of the system's keyboard list, drawn to show what to look for. */
@Composable
private fun SettingsRow(title: String, subtitle: String?, on: Boolean, highlight: Boolean) {
    val colors = ValetTheme.colors
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .background(if (highlight) colors.accentTint else Color.Transparent)
                .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (highlight) Logo(28.dp, colors.accent)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Label(title, 15.sp, colors.text, FontWeight.SemiBold)
            if (subtitle != null) Label(subtitle, 13.sp, colors.textMuted)
        }
        Box(
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
            modifier =
                Modifier.width(44.dp)
                    .height(26.dp)
                    .clip(CircleShape)
                    .background(if (on) colors.accent else colors.keySpecial)
                    .padding(3.dp),
        ) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(Color.White))
        }
    }
}

/** A row of the system's input method picker, drawn to show what to tap. */
@Composable
private fun PickerRow(title: String, subtitle: String, on: Boolean) {
    val colors = ValetTheme.colors
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (on) colors.accentTint else Color.Transparent)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Label(title, 15.sp, colors.text, FontWeight.SemiBold)
            Label(subtitle, 13.sp, colors.textMuted)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.size(22.dp)
                    .border(2.dp, if (on) colors.accent else colors.keySpecial, CircleShape),
        ) {
            if (on) Box(Modifier.size(10.dp).clip(CircleShape).background(colors.accent))
        }
    }
}
