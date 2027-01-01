package com.jossephus.valet.ui.keyboard

import android.media.AudioManager
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.jossephus.valet.ui.theme.ValetTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Press feedback from Settings; the keyboard provides it around its keys. */
data class KeyFeedback(
    val vibrate: Boolean = true,
    val sound: Boolean = false,
    val bubble: Boolean = true,
)

val LocalKeyFeedback = staticCompositionLocalOf { KeyFeedback() }

/**
 * A labelled key in a [KeyRow]; `special` keys (shift, ⌫, ?123, ↵) use the lighter shade. [bubble]
 * keys show their label above the finger while held; by default letters do and special keys don't.
 */
@Composable
internal fun RowScope.Key(
    label: String,
    weight: Float = 1f,
    special: Boolean = false,
    highlighted: Boolean = false,
    hint: String? = null,
    fontSize: TextUnit = 22.sp,
    repeat: Boolean = false,
    bubble: Boolean = !special,
    onLongPress: (() -> Unit)? = null,
    onTap: () -> Unit,
) {
    val colors = ValetTheme.colors
    val background =
        when {
            highlighted -> colors.text
            special -> colors.keySpecial
            else -> colors.key
        }
    KeySurface(
        modifier = Modifier.weight(weight).fillMaxHeight(),
        color = background,
        pressedColor = colors.keyPressed,
        repeat = repeat,
        // Only single characters: a bubble saying "space" or "Next keyboard" adds nothing.
        bubble = label.takeIf { bubble && it.codePointCount(0, it.length) <= 2 },
        onLongPress = onLongPress,
        onTap = onTap,
    ) {
        BasicText(
            label,
            style =
                TextStyle(
                    color = if (highlighted) colors.background else colors.text,
                    fontSize = fontSize,
                ),
            modifier = Modifier.align(Alignment.Center),
        )
        if (hint != null) {
            BasicText(
                hint,
                style = TextStyle(color = colors.textMuted, fontSize = 10.sp),
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 4.dp),
            )
        }
    }
}

/**
 * A key with press feedback (vibration, click and the [bubble] above the finger, as Settings asks).
 * `repeat` keys fire on touch-down and keep firing while held (backspace); others fire on release,
 * or [onLongPress] when held.
 */
@Composable
internal fun KeySurface(
    modifier: Modifier,
    color: Color,
    pressedColor: Color,
    repeat: Boolean = false,
    bubble: String? = null,
    onLongPress: (() -> Unit)? = null,
    onTap: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val feedback by rememberUpdatedState(LocalKeyFeedback.current)
    val audio = remember(view) { view.context.getSystemService(AudioManager::class.java) }
    val tap by rememberUpdatedState(onTap)
    val longPress by rememberUpdatedState(onLongPress)
    val longPressTimeout = LocalViewConfiguration.current.longPressTimeoutMillis
    // Raised while pressed so the bubble draws over the neighbouring keys.
    Box(modifier.zIndex(if (pressed) 1f else 0f)) {
        Box(
            modifier =
                Modifier.matchParentSize()
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (pressed) pressedColor else color)
                    .pointerInput(repeat) {
                        awaitEachGesture {
                            awaitFirstDown()
                            pressed = true
                            if (feedback.vibrate)
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            if (feedback.sound)
                                audio?.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, -1f)
                            var longFired = false
                            val timer: Job =
                                scope.launch {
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
            content = content,
        )
        if (pressed && bubble != null && feedback.bubble) KeyBubble(bubble)
    }
}

/**
 * The pressed key's label in a card just above it, wider than the key, so the finger doesn't hide
 * which letter it's on. It's laid out at the key's size and drawn outside it; nothing above clips,
 * and the top row's bubble lands on the keyboard's own top bar.
 */
@Composable
private fun BoxScope.KeyBubble(label: String) {
    val colors = ValetTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.matchParentSize()
                .layout { measurable, constraints ->
                    val width =
                        maxOf((constraints.maxWidth * 1.5f).toInt(), BubbleMinWidth.roundToPx())
                    val height = BubbleHeight.roundToPx()
                    val placeable = measurable.measure(Constraints.fixed(width, height))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(
                            (constraints.maxWidth - width) / 2,
                            -height - BubbleGap.roundToPx(),
                        )
                    }
                }
                .shadow(6.dp, shape)
                .background(colors.key, shape),
    ) {
        BasicText(label, style = TextStyle(color = colors.text, fontSize = 32.sp))
    }
}

private val BubbleMinWidth = 52.dp
private val BubbleHeight = 64.dp
private val BubbleGap = 4.dp

private const val REPEAT_INTERVAL_MS = 50L
