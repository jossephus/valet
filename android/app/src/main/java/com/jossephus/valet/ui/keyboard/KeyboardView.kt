package com.jossephus.valet.ui.keyboard

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.valet.R
import com.jossephus.valet.ui.theme.ValetTheme
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay

/** What the keyboard shows; owned by the IME service. */
data class KeyboardUiState(
    val listening: Boolean = false,
    val stopping: Boolean = false,
    /** One-line status: model loading, errors, permission hints, live speed. */
    val status: String? = null,
    val enterLabel: String = "↵",
    val shift: ShiftState = ShiftState.Off,
    val language: KeyboardLanguage = KeyboardLanguage.English,
    val amharicLayout: AmharicLayout = AmharicLayout.Phonetic,
    /** Syllable picker: the consonant just tapped, whose vowel forms the top row offers. */
    val pendingSyllable: Char? = null,
    val feedback: KeyFeedback = KeyFeedback(),
) {
    val amharic: Boolean get() = language == KeyboardLanguage.Amharic

    val syllablePicker: Boolean get() = amharic && amharicLayout == AmharicLayout.Syllables
}

interface KeyboardActions {
    /** The logo went down: starts dictation, or stops one that is running. */
    fun onTalkPress()

    /** The logo came up; [held] means it was a hold (push-to-talk), not a tap. */
    fun onTalkRelease(held: Boolean)

    /** ✕ while listening: stop and remove what this dictation typed. */
    fun onCancelDictation()

    fun onText(text: String)

    fun onShift()

    fun onSpace()

    fun onBackspace()

    fun onEnter()

    fun onSwitchKeyboard()

    fun onPickKeyboard()

    fun onOpenApp()

    /** Opens the app on its Settings screen. */
    fun onOpenSettings()

    fun onToggleLanguage()

    fun onToggleAmharicLayout()

    /** Syllable picker: a consonant key; types its first form and offers the rest. */
    fun onSyllableBase(base: Char)

    /** Syllable picker: one of the offered forms; replaces the consonant just typed. */
    fun onSyllableForm(form: String)
}

private val RowHeight = 50.dp
private val RowGap = 9.dp
private val KeyGap = 5.dp

/** The picker needs a fifth row (vowel forms), so its rows are a little shorter and closer. */
private val PickerRowHeight = 44.dp
private val PickerRowGap = 7.dp

/**
 * QWERTY keyboard with a top bar: status on the left, "Valet menu" and the
 * Valet logo on the right. Tap the logo to dictate Amharic (stops at the end of
 * the sentence), or hold it to talk and let go to stop.
 */
@Composable
fun KeyboardView(state: KeyboardUiState, bottomInsetPx: Int, actions: KeyboardActions) {
    val colors = ValetTheme.colors
    val bottomInset = with(LocalDensity.current) { bottomInsetPx.toDp() }
    var page by remember { mutableStateOf(KeyboardPage.Letters) }
    CompositionLocalProvider(LocalKeyFeedback provides state.feedback) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.background)
            .padding(bottom = bottomInset)
            .padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
    ) {
        TopBar(
            state = state,
            menuOpen = page == KeyboardPage.Menu,
            onMenu = { page = if (page == KeyboardPage.Menu) KeyboardPage.Letters else KeyboardPage.Menu },
            actions = actions,
        )
        // Every page of a layout keeps the same height so the app's layout doesn't jump.
        val height = if (state.syllablePicker) PickerRowHeight * 5 + PickerRowGap * 4 else RowHeight * 4 + RowGap * 3
        Box(Modifier.fillMaxWidth().height(height)) {
            when (page) {
                KeyboardPage.Letters ->
                    if (state.syllablePicker) SyllableGrid(state, actions, onPage = { page = it })
                    else KeyGrid(page, state, actions, onPage = { page = it })
                KeyboardPage.Symbols, KeyboardPage.MoreSymbols ->
                    KeyGrid(page, state, actions, onPage = { page = it })
                KeyboardPage.Emoji -> EmojiPanel(actions, onBack = { page = KeyboardPage.Letters })
                KeyboardPage.Menu -> MenuPanel(state, actions, onBack = { page = KeyboardPage.Letters })
            }
        }
    }
    }
}

/**
 * Status and "Valet menu" on the left, the talk logo on the right. While
 * listening the left side becomes a pill: ✕ (discard) and a live waveform,
 * and the logo turns into ✓ (finish). The logo stays in the same slot so a
 * push-to-talk hold isn't interrupted when the bar changes under the finger.
 */
@Composable
private fun TopBar(state: KeyboardUiState, menuOpen: Boolean, onMenu: () -> Unit, actions: KeyboardActions) {
    val colors = ValetTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().height(52.dp).padding(start = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.listening) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(40.dp).clip(CircleShape).background(colors.keySpecial)
                    .clickable(enabled = !state.stopping, onClick = actions::onCancelDictation),
            ) {
                BasicText("✕", style = TextStyle(color = colors.text, fontSize = 17.sp))
            }
            ListeningPill(state, Modifier.weight(1f))
        } else {
            BasicText(
                // Empty when idle: the logo explains itself, and the bar only speaks up when something needs attention.
                state.status.orEmpty(),
                style = TextStyle(color = colors.textMuted, fontSize = 14.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
            BasicText(
                "Valet menu",
                style = TextStyle(
                    color = if (menuOpen) colors.accent else colors.text,
                    fontSize = 14.sp,
                    fontWeight = if (menuOpen) FontWeight.ExtraBold else FontWeight.SemiBold,
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onMenu)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        TalkLogo(state, actions)
    }
}

/** Waveform and elapsed time; the bars are an animation, not the mic level. */
@Composable
private fun ListeningPill(state: KeyboardUiState, modifier: Modifier) {
    val colors = ValetTheme.colors
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            seconds++
        }
    }
    val phase by rememberInfiniteTransition(label = "wave").animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)),
        label = "phase",
    )
    Row(
        modifier = modifier.height(40.dp).clip(RoundedCornerShape(50)).background(colors.surface).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
    ) {
        val barColor = if (state.stopping) colors.textMuted else colors.recording
        WAVE_SHAPE.forEachIndexed { i, weight ->
            val level = 0.35f + 0.65f * (0.5f + 0.5f * sin(phase + i * 0.75f))
            Box(Modifier.width(3.dp).height((4 + 24 * weight * level).dp).clip(RoundedCornerShape(2.dp)).background(barColor))
        }
        BasicText(
            if (state.stopping) "Finishing…" else "%d:%02d".format(seconds / 60, seconds % 60),
            style = TextStyle(color = colors.textMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(start = 10.dp),
        )
    }
}

/** Bar heights across the waveform, tallest in the middle. */
private val WAVE_SHAPE = floatArrayOf(0.3f, 0.5f, 0.8f, 0.45f, 1f, 0.65f, 0.9f, 0.5f, 0.75f, 0.35f, 0.6f, 0.85f, 0.4f, 0.55f, 0.25f)

/** The Valet logo doubles as the talk button: tap toggles, hold is push-to-talk. Shows ✓ while listening. */
@Composable
private fun TalkLogo(state: KeyboardUiState, actions: KeyboardActions) {
    val colors = ValetTheme.colors
    val view = LocalView.current
    val longPressTimeout = LocalViewConfiguration.current.longPressTimeoutMillis
    val currentActions by rememberUpdatedState(actions)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (state.stopping) colors.keySpecial else colors.accent)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    val downAt = SystemClock.uptimeMillis()
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    currentActions.onTalkPress()
                    waitForUpOrCancellation()
                    currentActions.onTalkRelease(held = SystemClock.uptimeMillis() - downAt >= longPressTimeout)
                }
            },
    ) {
        if (state.listening) {
            BasicText("✓", style = TextStyle(color = if (state.stopping) colors.textMuted else colors.onAccent, fontSize = 20.sp, fontWeight = FontWeight.Bold))
        } else {
            Image(
                painter = painterResource(R.drawable.ic_valet_logo),
                contentDescription = "Talk",
                colorFilter = ColorFilter.tint(colors.onAccent),
                modifier = Modifier.size(30.dp),
            )
        }
    }
}

@Composable
private fun KeyGrid(page: KeyboardPage, state: KeyboardUiState, actions: KeyboardActions, onPage: (KeyboardPage) -> Unit) {
    val rows = when (page) {
        KeyboardPage.Symbols -> Layouts.symbols
        KeyboardPage.MoreSymbols ->
            if (state.amharic) Layouts.moreSymbols.take(2) + listOf(Layouts.geezSymbols) else Layouts.moreSymbols
        else -> Layouts.letters
    }
    val upper = page == KeyboardPage.Letters && state.shift != ShiftState.Off
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(RowGap)) {
        KeyRow { rows[0].forEach { CharacterKey(it, upper, actions) } }
        KeyRow {
            // The letters' middle row is indented by half a key, as on any QWERTY.
            if (page == KeyboardPage.Letters) Spacer(Modifier.weight(0.5f))
            rows[1].forEach { CharacterKey(it, upper, actions) }
            if (page == KeyboardPage.Letters) Spacer(Modifier.weight(0.5f))
        }
        KeyRow {
            when (page) {
                KeyboardPage.Letters -> Key(
                    label = if (state.shift == ShiftState.Locked) "⇪" else "⇧",
                    weight = 1.5f,
                    special = true,
                    highlighted = state.shift != ShiftState.Off,
                    onTap = actions::onShift,
                )
                KeyboardPage.Symbols -> Key("=\\<", weight = 1.5f, special = true, fontSize = 15.sp) { onPage(KeyboardPage.MoreSymbols) }
                else -> Key("?123", weight = 1.5f, special = true, fontSize = 15.sp) { onPage(KeyboardPage.Symbols) }
            }
            rows[2].forEach { CharacterKey(it, upper, actions) }
            Key("⌫", weight = 1.5f, special = true, fontSize = 20.sp, repeat = true, onTap = actions::onBackspace)
        }
        BottomRow(state, actions, onLetters = page == KeyboardPage.Letters, onPage = onPage)
    }
}

/**
 * Amharic by syllable, as on fyn ግዕዝ: tap a consonant to type its first form,
 * then pick another vowel form from the top row, which otherwise holds Ge'ez punctuation.
 */
@Composable
private fun SyllableGrid(state: KeyboardUiState, actions: KeyboardActions, onPage: (KeyboardPage) -> Unit) {
    val pending = state.pendingSyllable
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(PickerRowGap)) {
        KeyRow {
            if (pending != null) {
                val forms = Ethiopic.forms(pending)
                forms.forEach { form ->
                    Key(form, special = true, bubble = true, fontSize = if (forms.size > 8) 18.sp else 22.sp) { actions.onSyllableForm(form) }
                }
            } else {
                Layouts.geezPunctuation.forEach { mark -> Key(mark, special = true, bubble = true) { actions.onText(mark) } }
            }
        }
        KeyRow { Layouts.syllables[0].forEach { SyllableKey(it, actions) } }
        KeyRow { Layouts.syllables[1].forEach { SyllableKey(it, actions) } }
        KeyRow {
            Layouts.syllables[2].forEach { SyllableKey(it, actions) }
            Key("⌫", weight = 3f, special = true, fontSize = 20.sp, repeat = true, onTap = actions::onBackspace)
        }
        BottomRow(state, actions, onLetters = true, onPage = onPage)
    }
}

@Composable
private fun RowScope.SyllableKey(key: CharKey, actions: KeyboardActions) {
    Key(
        label = key.label,
        hint = key.hint,
        fontSize = 20.sp,
        onLongPress = key.hint?.let { hint -> { actions.onSyllableBase(hint[0]) } },
        onTap = { actions.onSyllableBase(key.label[0]) },
    )
}

/** Page switch, punctuation, language toggle, space (long-press: pick keyboard) and enter. */
@Composable
private fun ColumnScope.BottomRow(
    state: KeyboardUiState,
    actions: KeyboardActions,
    onLetters: Boolean,
    onPage: (KeyboardPage) -> Unit,
) {
    val comma = if (state.amharic) "፣" else ","
    val stop = if (state.amharic) "።" else "."
    KeyRow {
        if (onLetters) {
            Key("?123", weight = 1.5f, special = true, fontSize = 15.sp) { onPage(KeyboardPage.Symbols) }
        } else {
            Key(if (state.amharic) "ሀሁ" else "ABC", weight = 1.5f, special = true, fontSize = 15.sp) { onPage(KeyboardPage.Letters) }
        }
        Key(comma, special = true, hint = if (state.amharic) "፤" else null, onLongPress = if (state.amharic) ({ actions.onText("፤") }) else null) {
            actions.onText(comma)
        }
        // Names the language a tap switches to.
        Key(if (state.amharic) "EN" else "አማ", special = true, fontSize = 15.sp, onTap = actions::onToggleLanguage)
        Key("\u263A\uFE0E", special = true, fontSize = 24.sp) { onPage(KeyboardPage.Emoji) }
        Key(
            if (state.amharic) "አማርኛ" else "English",
            weight = 3f,
            fontSize = 15.sp,
            onLongPress = actions::onPickKeyboard,
            onTap = actions::onSpace,
        )
        Key(stop, special = true, hint = if (state.amharic) "፡" else null, onLongPress = if (state.amharic) ({ actions.onText("፡") }) else null) {
            actions.onText(stop)
        }
        Key(state.enterLabel, weight = 1.5f, special = true, fontSize = 24.sp, onTap = actions::onEnter)
    }
}

/** A row that takes an equal share of its page's height. */
@Composable
private fun ColumnScope.KeyRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().weight(1f),
        horizontalArrangement = Arrangement.spacedBy(KeyGap),
        content = content,
    )
}

@Composable
private fun RowScope.CharacterKey(key: CharKey, upper: Boolean, actions: KeyboardActions) {
    val text = if (upper) key.label.uppercase() else key.label
    Key(
        label = text,
        hint = key.hint,
        onLongPress = key.hint?.let { hint -> { actions.onText(hint) } },
        onTap = { actions.onText(text) },
    )
}

@Composable
private fun EmojiPanel(actions: KeyboardActions, onBack: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(RowGap)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(8),
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            items(Layouts.emoji) { emoji ->
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { actions.onText(emoji) },
                ) {
                    BasicText(emoji, style = TextStyle(fontSize = 24.sp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(RowHeight), horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
            Key("ABC", weight = 1.5f, special = true, fontSize = 15.sp, onTap = onBack)
            Key("space", weight = 5f, fontSize = 15.sp, onTap = actions::onSpace)
            Key("⌫", weight = 1.5f, special = true, fontSize = 20.sp, repeat = true, onTap = actions::onBackspace)
        }
    }
}

@Composable
private fun MenuPanel(state: KeyboardUiState, actions: KeyboardActions, onBack: () -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(RowGap),
        modifier = Modifier.fillMaxSize(),
    ) {
        KeyRow {
            Key("Next keyboard", fontSize = 15.sp, special = true) {
                onBack()
                actions.onSwitchKeyboard()
            }
            Key("Choose keyboard", fontSize = 15.sp, special = true) {
                onBack()
                actions.onPickKeyboard()
            }
        }
        KeyRow {
            Key("Settings", fontSize = 15.sp, special = true) {
                onBack()
                actions.onOpenSettings()
            }
            val layout = when (state.amharicLayout) {
                AmharicLayout.Phonetic -> "Amharic: phonetic"
                AmharicLayout.Syllables -> "Amharic: ሀ ሁ ሂ picker"
            }
            Key(layout, fontSize = 15.sp, special = true) {
                onBack()
                actions.onToggleAmharicLayout()
            }
        }
        Spacer(Modifier.weight(1f))
        KeyRow { Key("Back to keys", fontSize = 15.sp, onTap = onBack) }
    }
}
