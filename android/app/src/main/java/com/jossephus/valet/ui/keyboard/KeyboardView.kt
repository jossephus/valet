package com.jossephus.valet.ui.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.valet.ui.theme.ValetTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the keyboard shows; owned by the IME service. */
data class KeyboardUiState(
    val listening: Boolean = false,
    val stopping: Boolean = false,
    /** One-line status: model loading, errors, permission hints, live speed. */
    val status: String? = null,
    val enterLabel: String = "⏎",
)

interface KeyboardActions {
    fun onMic()

    fun onSpace()

    fun onBackspace()

    fun onEnter()

    fun onSwitchKeyboard()

    fun onPickKeyboard()
}

/** Voice-first keyboard: a big 🎤 key and the few keys needed to tidy dictated text. */
@Composable
fun KeyboardView(state: KeyboardUiState, bottomInsetPx: Int, actions: KeyboardActions) {
    val colors = ValetTheme.colors
    val bottomInset = with(LocalDensity.current) { bottomInsetPx.toDp() }
    Column(
        modifier = Modifier.fillMaxWidth().background(colors.background).padding(bottom = bottomInset).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BasicText(
            text = state.status ?: if (state.listening) "ያዳምጣል… / Listening…" else "Tap 🎤 to dictate Amharic",
            style = TextStyle(color = colors.textMuted, fontSize = 13.sp, textAlign = TextAlign.Center),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        )
        MicKey(state, actions::onMic)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Key("🌐", weight = 1f, special = true, onLongPress = actions::onPickKeyboard, onTap = actions::onSwitchKeyboard)
            Key("space", weight = 4f, onTap = actions::onSpace)
            Key("⌫", weight = 1.3f, special = true, repeat = true, onTap = actions::onBackspace)
            Key(state.enterLabel, weight = 1.3f, special = true, onTap = actions::onEnter)
        }
    }
}

@Composable
private fun MicKey(state: KeyboardUiState, onTap: () -> Unit) {
    val colors = ValetTheme.colors
    val background = if (state.listening) colors.recording else colors.accent
    val label = when {
        state.stopping -> "…"
        state.listening -> "■  Stop"
        else -> "🎤"
    }
    KeySurface(
        modifier = Modifier.fillMaxWidth().height(72.dp),
        color = background,
        pressedColor = background.copy(alpha = 0.8f),
        onTap = onTap,
    ) {
        BasicText(label, style = TextStyle(color = colors.onAccent, fontSize = 26.sp))
    }
}

@Composable
private fun RowScope.Key(
    label: String,
    weight: Float,
    special: Boolean = false,
    repeat: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    onTap: () -> Unit,
) {
    val colors = ValetTheme.colors
    KeySurface(
        modifier = Modifier.weight(weight).height(52.dp),
        color = if (special) colors.keySpecial else colors.key,
        pressedColor = colors.keyPressed,
        repeat = repeat,
        onLongPress = onLongPress,
        onTap = onTap,
    ) {
        BasicText(label, style = TextStyle(color = colors.text, fontSize = if (label.length > 2) 15.sp else 20.sp))
    }
}

/**
 * A key with press feedback. `repeat` keys fire on touch-down and keep firing
 * while held (backspace); others fire on release, or [onLongPress] when held.
 */
@Composable
private fun KeySurface(
    modifier: Modifier,
    color: Color,
    pressedColor: Color,
    repeat: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    onTap: () -> Unit,
    content: @Composable () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val tap by rememberUpdatedState(onTap)
    val longPress by rememberUpdatedState(onLongPress)
    val longPressTimeout = LocalViewConfiguration.current.longPressTimeoutMillis
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (pressed) pressedColor else color)
            .pointerInput(repeat) {
                awaitEachGesture {
                    awaitFirstDown()
                    pressed = true
                    var longFired = false
                    val timer: Job = scope.launch {
                        if (repeat) {
                            tap()
                            delay(longPressTimeout)
                            while (true) {
                                tap()
                                delay(REPEAT_INTERVAL_MS)
                            }
                        } else if (longPress != null) {
                            delay(longPressTimeout)
                            longFired = true
                            longPress?.invoke()
                        }
                    }
                    val up = waitForUpOrCancellation()
                    timer.cancel()
                    pressed = false
                    if (up != null && !repeat && !longFired) tap()
                }
            },
    ) {
        content()
    }
}

private const val REPEAT_INTERVAL_MS = 50L
