package com.jossephus.valet.ui.keyboard

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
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

/**
 * Status and "Valet menu" on the left, the talk logo on the right. While listening the left side
 * becomes a pill: ✕ (discard) and a live waveform, and the logo turns into ✓ (finish). The logo
 * stays in the same slot so a push-to-talk hold isn't interrupted when the bar changes under the
 * finger.
 */
@Composable
internal fun TopBar(
    state: KeyboardUiState,
    menuOpen: Boolean,
    onMenu: () -> Unit,
    clipboardOpen: Boolean,
    onClipboard: () -> Unit,
    actions: KeyboardActions,
) {
    val colors = ValetTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().height(52.dp).padding(start = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.recording != Recording.Idle) {
            val stopping = state.recording == Recording.Finishing
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier.size(40.dp)
                        .clip(CircleShape)
                        .background(colors.keySpecial)
                        .clickable(enabled = !stopping, onClick = actions::onCancelDictation),
            ) {
                BasicText("✕", style = TextStyle(color = colors.text, fontSize = 17.sp))
            }
            ListeningPill(stopping, Modifier.weight(1f))
        } else if (state.suggestions.isNotEmpty() && !menuOpen && !clipboardOpen) {
            SuggestionBar(state.suggestions, actions::onSuggestion, Modifier.weight(1f))
        } else {
            if (state.clipboardEnabled) ClipboardButton(clipboardOpen, onClipboard)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                val fresh = state.freshClip
                when {
                    // Status (errors, hints) wins; otherwise offer what was just copied; otherwise
                    // nothing.
                    state.status != null ->
                        BasicText(
                            state.status,
                            style = TextStyle(color = colors.textMuted, fontSize = 14.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    fresh != null && !clipboardOpen ->
                        PasteChip(fresh.text) { actions.onPasteClip(fresh.text) }
                }
            }
            BasicText(
                "Valet menu",
                style =
                    TextStyle(
                        color = if (menuOpen) colors.accent else colors.text,
                        fontSize = 14.sp,
                        fontWeight = if (menuOpen) FontWeight.ExtraBold else FontWeight.SemiBold,
                    ),
                modifier =
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onMenu)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        // Dictation types Amharic words, which a digit-only field would reject.
        if (state.fieldKind == FieldKind.Text || state.recording != Recording.Idle)
            TalkLogo(state.recording, actions)
    }
}

/** Waveform and elapsed time; the bars are an animation, not the mic level. */
@Composable
private fun ListeningPill(stopping: Boolean, modifier: Modifier) {
    val colors = ValetTheme.colors
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            seconds++
        }
    }
    val phase by
        rememberInfiniteTransition(label = "wave")
            .animateFloat(
                initialValue = 0f,
                targetValue = (2 * PI).toFloat(),
                animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)),
                label = "phase",
            )
    Row(
        modifier =
            modifier
                .height(40.dp)
                .clip(RoundedCornerShape(50))
                .background(colors.surface)
                .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
    ) {
        val barColor = if (stopping) colors.textMuted else colors.recording
        // Read the animated value during draw, so it doesn't recompose or resize the row.
        Canvas(Modifier.size(width = (WAVE_SHAPE.size * 6 - 3).dp, height = 28.dp)) {
            WAVE_SHAPE.forEachIndexed { i, weight ->
                val level = 0.35f + 0.65f * (0.5f + 0.5f * sin(phase + i * 0.75f))
                val height = (4 + 24 * weight * level).dp.toPx()
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset((i * 6).dp.toPx(), (size.height - height) / 2),
                    size = Size(3.dp.toPx(), height),
                    cornerRadius = CornerRadius(1.5.dp.toPx()),
                )
            }
        }
        BasicText(
            if (stopping) "Finishing…" else "%d:%02d".format(seconds / 60, seconds % 60),
            style =
                TextStyle(
                    color = colors.textMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            modifier = Modifier.padding(start = 10.dp),
        )
    }
}

/** Bar heights across the waveform, tallest in the middle. */
private val WAVE_SHAPE =
    floatArrayOf(
        0.3f,
        0.5f,
        0.8f,
        0.45f,
        1f,
        0.65f,
        0.9f,
        0.5f,
        0.75f,
        0.35f,
        0.6f,
        0.85f,
        0.4f,
        0.55f,
        0.25f,
    )

/**
 * The Valet logo doubles as the talk button: tap toggles, hold is push-to-talk. Shows ✓ while
 * listening.
 */
@Composable
private fun TalkLogo(recording: Recording, actions: KeyboardActions) {
    val stopping = recording == Recording.Finishing
    val colors = ValetTheme.colors
    val view = LocalView.current
    val longPressTimeout = LocalViewConfiguration.current.longPressTimeoutMillis
    val currentActions by rememberUpdatedState(actions)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.size(44.dp)
                .clip(CircleShape)
                .background(if (stopping) colors.keySpecial else colors.accent)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown()
                        val downAt = SystemClock.uptimeMillis()
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        currentActions.onTalkPress()
                        waitForUpOrCancellation()
                        currentActions.onTalkRelease(
                            held = SystemClock.uptimeMillis() - downAt >= longPressTimeout
                        )
                    }
                },
    ) {
        if (recording != Recording.Idle) {
            BasicText(
                "✓",
                style =
                    TextStyle(
                        color = if (stopping) colors.textMuted else colors.onAccent,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    ),
            )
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
private fun ClipboardButton(open: Boolean, onClick: () -> Unit) {
    val colors = ValetTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.size(36.dp)
                .clip(CircleShape)
                .background(if (open) colors.accent else colors.keySpecial)
                .clickable(onClick = onClick),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_clipboard),
            contentDescription = "Clipboard",
            colorFilter = ColorFilter.tint(if (open) colors.onAccent else colors.text),
            modifier = Modifier.size(18.dp),
        )
    }
}

/** "Paste" and the start of what was just copied; a tap pastes it. */
@Composable
private fun PasteChip(text: String, onPaste: () -> Unit) {
    val colors = ValetTheme.colors
    Row(
        modifier =
            Modifier.clip(RoundedCornerShape(50))
                .background(colors.accentTint)
                .clickable(onClick = onPaste)
                .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BasicText(
            "Paste",
            style =
                TextStyle(color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
        )
        BasicText(
            text.replace('\n', ' '),
            style = TextStyle(color = colors.text, fontSize = 13.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Three suggestions, the best one bold in the middle (Wereket board 23). It takes over the bar's
 * left side while a word is being typed.
 */
@Composable
private fun SuggestionBar(slots: List<String>, onPick: (String) -> Unit, modifier: Modifier) {
    val colors = ValetTheme.colors
    Row(modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        slots.forEachIndexed { i, word ->
            if (i > 0) Box(Modifier.width(1.dp).height(20.dp).background(colors.keySpecial))
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp)).clickable(
                        enabled = word.isNotEmpty()
                    ) {
                        onPick(word)
                    },
            ) {
                BasicText(
                    word,
                    style =
                        TextStyle(
                            color = colors.text,
                            fontSize = 18.sp,
                            fontWeight = if (i == 1) FontWeight.Bold else FontWeight.Medium,
                        ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
