package com.jossephus.valet.ui.screens.Settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jossephus.valet.download.DownloadState
import com.jossephus.valet.service.asr.VoiceModels
import com.jossephus.valet.settings.AmharicLayout
import com.jossephus.valet.settings.Settings
import com.jossephus.valet.settings.ThemeMode
import com.jossephus.valet.settings.ValetSettings
import com.jossephus.valet.ui.screens.Dictation.DictationViewModel
import com.jossephus.valet.ui.screens.Label
import com.jossephus.valet.ui.screens.PillButton
import com.jossephus.valet.ui.screens.SectionLabel
import com.jossephus.valet.ui.screens.mb
import com.jossephus.valet.ui.theme.ValetTheme
import com.jossephus.valet.words.Dictionaries

/**
 * Keys, Amharic typing, voice and about (Wereket board 17). Changes are saved as they're made; the
 * keyboard reads them the next time it opens.
 */
@Composable
fun SettingsScreen(viewModel: DictationViewModel, onChangeModel: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = ValetTheme.colors
    val settings by ValetSettings.state.collectAsStateWithLifecycle()
    val model by viewModel.model.collectAsStateWithLifecycle()
    val models by viewModel.models.collectAsStateWithLifecycle()
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull()
    }
    val update = { change: (Settings) -> Settings -> ValetSettings.update(context, change) }
    val words by Dictionaries.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { Dictionaries.refresh(context) }
    BackHandler(onBack = onBack)

    Column(
        Modifier.fillMaxSize()
            .background(colors.surface)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, bottom = 40.dp)
    ) {
        Label(
            "‹ Back",
            15.sp,
            colors.accent,
            FontWeight.SemiBold,
            Modifier.padding(top = 20.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onBack)
                .padding(vertical = 6.dp),
        )
        BasicText(
            "Settings",
            style =
                TextStyle(
                    color = colors.text,
                    fontSize = 32.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.03).em,
                ),
            modifier = Modifier.padding(top = 18.dp, bottom = 4.dp),
        )

        Section("APPEARANCE") {
            RadioRow(
                "Match the phone",
                "Follows dark mode in system settings",
                settings.theme == ThemeMode.System,
            ) {
                update { it.copy(theme = ThemeMode.System) }
            }
            Divider()
            RadioRow("Light", "Snow keys on a frost tray", settings.theme == ThemeMode.Light) {
                update { it.copy(theme = ThemeMode.Light) }
            }
            Divider()
            RadioRow("Dark", "Charcoal keys, easier at night", settings.theme == ThemeMode.Dark) {
                update { it.copy(theme = ThemeMode.Dark) }
            }
        }
        Section("KEYS") {
            ToggleRow("Vibrate on keypress", null, settings.vibrate) { on ->
                update { it.copy(vibrate = on) }
            }
            Divider()
            ToggleRow("Sound on keypress", null, settings.sound) { on ->
                update { it.copy(sound = on) }
            }
            Divider()
            ToggleRow("Show the letter above your finger", null, settings.keyBubble) { on ->
                update { it.copy(keyBubble = on) }
            }
        }
        Section("AMHARIC TYPING") {
            RadioRow(
                "Type it the way it sounds",
                "selam → ሰላም",
                settings.amharicLayout == AmharicLayout.Phonetic,
            ) {
                update { it.copy(amharicLayout = AmharicLayout.Phonetic) }
            }
            Divider()
            RadioRow(
                "Pick from the letter grid",
                "ሰ → ሰ ሱ ሲ ሳ ሴ ስ ሶ",
                settings.amharicLayout == AmharicLayout.Syllables,
            ) {
                update { it.copy(amharicLayout = AmharicLayout.Syllables) }
            }
        }
        Section("VOICE") {
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .clickable(enabled = VoiceModels.choosable, onClick = onChangeModel)
                        .padding(horizontal = 18.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TwoLines(
                    model.title,
                    if (models == DownloadState.Installed)
                        "${mb(model.downloadBytes)} · works offline"
                    else "${mb(model.downloadBytes)} · not downloaded yet",
                    Modifier.weight(1f),
                )
                if (VoiceModels.choosable)
                    Label("Change ›", 13.sp, colors.accent, FontWeight.SemiBold)
            }
            Divider()
            ToggleRow(
                "Stop at end of sentence",
                "After a tap on the logo. Off: listens until you tap ✓",
                settings.stopOnTap,
            ) { on ->
                update { it.copy(stopOnTap = on) }
            }
        }
        Section("WORD SUGGESTIONS") {
            ToggleRow(
                "Suggest words",
                "Fixes spellings like አመት → ዓመት and learns your words, on this phone only",
                settings.suggestions,
            ) { on ->
                update { it.copy(suggestions = on) }
            }
            Divider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TwoLines("Amharic word list", wordListLine(words), Modifier.weight(1f))
                if (words == DownloadState.Missing || words is DownloadState.Failed) {
                    PillButton(
                        if (words is DownloadState.Failed) "Retry" else "Download",
                        { Dictionaries.download(context) },
                    )
                }
            }
        }
        Section("CLIPBOARD") {
            ToggleRow(
                "Keep copied text",
                "Last 20 items, gone after an hour unless pinned. Passwords are never kept.",
                settings.clipboard,
            ) { on ->
                update { it.copy(clipboard = on) }
            }
        }
        Section("ABOUT") {
            Row(Modifier.padding(horizontal = 18.dp, vertical = 15.dp)) {
                TwoLines(
                    "Everything stays on your phone",
                    "Valet only goes online to download the voice model and word list",
                    Modifier,
                )
            }
            Divider()
            Row(Modifier.padding(horizontal = 18.dp, vertical = 15.dp)) {
                // Apache-2.0 asks for credit where the word list is used.
                TwoLines("Word list", "Built from the AfriBERTa corpus (Apache-2.0)", Modifier)
            }
            Divider()
            Row(Modifier.padding(horizontal = 18.dp, vertical = 15.dp)) {
                TwoLines("Version", version ?: "unknown", Modifier)
            }
        }
    }
}

private fun wordListLine(state: DownloadState): String {
    val size = mb(Dictionaries.AMHARIC.gzBytes)
    return when (state) {
        DownloadState.Installed -> "100,000 words · $size · downloaded"
        is DownloadState.Downloading -> "Downloading · ${mb(state.done)} of $size"
        is DownloadState.Failed -> state.message
        else -> "100,000 words · $size · not downloaded yet"
    }
}

@Composable
private fun Section(title: String, rows: @Composable () -> Unit) {
    SectionLabel(title, Modifier.padding(start = 4.dp, top = 24.dp, bottom = 10.dp))
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ValetTheme.colors.background)
    ) {
        rows()
    }
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(ValetTheme.colors.keySpecial))
}

@Composable
private fun TwoLines(title: String, subtitle: String?, modifier: Modifier) {
    val colors = ValetTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Label(title, 15.sp, colors.text, FontWeight.SemiBold)
        if (subtitle != null) Label(subtitle, 13.sp, colors.textMuted)
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    val colors = ValetTheme.colors
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clickable { onChange(!on) }
                .padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TwoLines(title, subtitle, Modifier.weight(1f))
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

@Composable
private fun RadioRow(title: String, subtitle: String, on: Boolean, onPick: () -> Unit) {
    val colors = ValetTheme.colors
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .background(if (on) colors.accentTint else Color.Transparent)
                .clickable(onClick = onPick)
                .padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TwoLines(title, subtitle, Modifier.weight(1f))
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
