package com.jossephus.valet.ui.keyboard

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.valet.ui.theme.ValetTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A labelled key in a [KeyRow]; `special` keys (shift, ⌫, ?123, ↵) use the lighter shade. */
@Composable
internal fun RowScope.Key(
    label: String,
    weight: Float = 1f,
    special: Boolean = false,
    highlighted: Boolean = false,
    hint: String? = null,
    fontSize: TextUnit = 22.sp,
    repeat: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    onTap: () -> Unit,
) {
    val colors = ValetTheme.colors
    val background = when {
        highlighted -> colors.text
        special -> colors.keySpecial
        else -> colors.key
    }
    KeySurface(
        modifier = Modifier.weight(weight).fillMaxHeight(),
        color = background,
        pressedColor = colors.keyPressed,
        repeat = repeat,
        onLongPress = onLongPress,
        onTap = onTap,
    ) {
        BasicText(
            label,
            style = TextStyle(color = if (highlighted) colors.background else colors.text, fontSize = fontSize),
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
 * A key with press feedback. `repeat` keys fire on touch-down and keep firing
 * while held (backspace); others fire on release, or [onLongPress] when held.
 */
@Composable
internal fun KeySurface(
    modifier: Modifier,
    color: Color,
    pressedColor: Color,
    repeat: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    onTap: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val tap by rememberUpdatedState(onTap)
    val longPress by rememberUpdatedState(onLongPress)
    val longPressTimeout = LocalViewConfiguration.current.longPressTimeoutMillis
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (pressed) pressedColor else color)
            .pointerInput(repeat) {
                awaitEachGesture {
                    awaitFirstDown()
                    pressed = true
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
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
        content = content,
    )
}

private const val REPEAT_INTERVAL_MS = 50L
