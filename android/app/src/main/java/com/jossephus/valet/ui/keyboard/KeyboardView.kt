package com.jossephus.valet.ui.keyboard

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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

/** What the keyboard shows; owned by the IME service. */
data class KeyboardUiState(
    val listening: Boolean = false,
    val stopping: Boolean = false,
    /** One-line status: model loading, errors, permission hints, live speed. */
    val status: String? = null,
    val enterLabel: String = "↵",
    val shift: ShiftState = ShiftState.Off,
)

interface KeyboardActions {
    /** The logo went down: starts dictation, or stops one that is running. */
    fun onTalkPress()

    /** The logo came up; [held] means it was a hold (push-to-talk), not a tap. */
    fun onTalkRelease(held: Boolean)

    fun onText(text: String)

    fun onShift()

    fun onSpace()

    fun onBackspace()

    fun onEnter()

    fun onSwitchKeyboard()

    fun onPickKeyboard()

    fun onOpenApp()
}

private val RowHeight = 50.dp
private val RowGap = 9.dp
private val KeyGap = 5.dp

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
        // Every page keeps the same height so the app's layout doesn't jump.
        Box(Modifier.fillMaxWidth().height(RowHeight * 4 + RowGap * 3)) {
            when (page) {
                KeyboardPage.Letters, KeyboardPage.Symbols, KeyboardPage.MoreSymbols ->
                    KeyGrid(page, state, actions, onPage = { page = it })
                KeyboardPage.Emoji -> EmojiPanel(actions, onBack = { page = KeyboardPage.Letters })
                KeyboardPage.Menu -> MenuPanel(actions, onBack = { page = KeyboardPage.Letters })
            }
        }
    }
}

@Composable
private fun TopBar(state: KeyboardUiState, menuOpen: Boolean, onMenu: () -> Unit, actions: KeyboardActions) {
    val colors = ValetTheme.colors
    val status = state.status ?: if (state.listening) "Listening…" else "Hold Valet to talk"
    Row(
        modifier = Modifier.fillMaxWidth().height(48.dp).padding(start = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            status,
            style = TextStyle(color = if (state.listening) colors.text else colors.textMuted, fontSize = 15.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        BasicText(
            "Valet menu",
            style = TextStyle(
                color = colors.text,
                fontSize = 15.sp,
                fontWeight = if (menuOpen) FontWeight.Bold else FontWeight.SemiBold,
            ),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onMenu)
                .padding(horizontal = 8.dp, vertical = 6.dp),
        )
        TalkLogo(state, actions)
    }
}

/** The Valet logo doubles as the talk button: tap toggles, hold is push-to-talk. */
@Composable
private fun TalkLogo(state: KeyboardUiState, actions: KeyboardActions) {
    val colors = ValetTheme.colors
    val view = LocalView.current
    val longPressTimeout = LocalViewConfiguration.current.longPressTimeoutMillis
    val currentActions by rememberUpdatedState(actions)
    val tint = when {
        state.stopping -> colors.textMuted
        state.listening -> colors.recording
        else -> colors.text
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (state.listening) colors.recording.copy(alpha = 0.18f) else colors.background)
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
        Image(
            painter = painterResource(R.drawable.ic_valet_logo),
            contentDescription = "Talk",
            colorFilter = ColorFilter.tint(tint),
            modifier = Modifier.size(32.dp),
        )
    }
}

@Composable
private fun KeyGrid(page: KeyboardPage, state: KeyboardUiState, actions: KeyboardActions, onPage: (KeyboardPage) -> Unit) {
    val rows = when (page) {
        KeyboardPage.Symbols -> Layouts.symbols
        KeyboardPage.MoreSymbols -> Layouts.moreSymbols
        else -> Layouts.letters
    }
    val upper = page == KeyboardPage.Letters && state.shift != ShiftState.Off
    Column(verticalArrangement = Arrangement.spacedBy(RowGap)) {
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
        KeyRow {
            if (page == KeyboardPage.Letters) {
                Key("?123", weight = 1.5f, special = true, fontSize = 15.sp) { onPage(KeyboardPage.Symbols) }
            } else {
                Key("ABC", weight = 1.5f, special = true, fontSize = 15.sp) { onPage(KeyboardPage.Letters) }
            }
            Key(",", special = true) { actions.onText(",") }
            Key("\u263A\uFE0E", special = true, fontSize = 24.sp) { onPage(KeyboardPage.Emoji) }
            Key("English", weight = 4f, fontSize = 15.sp, onLongPress = actions::onPickKeyboard, onTap = actions::onSpace)
            Key(".", special = true) { actions.onText(".") }
            Key(state.enterLabel, weight = 1.5f, special = true, fontSize = 24.sp, onTap = actions::onEnter)
        }
    }
}

@Composable
private fun KeyRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(RowHeight),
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
        KeyRow {
            Key("ABC", weight = 1.5f, special = true, fontSize = 15.sp, onTap = onBack)
            Key("space", weight = 5f, fontSize = 15.sp, onTap = actions::onSpace)
            Key("⌫", weight = 1.5f, special = true, fontSize = 20.sp, repeat = true, onTap = actions::onBackspace)
        }
    }
}

@Composable
private fun MenuPanel(actions: KeyboardActions, onBack: () -> Unit) {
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
            Key("Open Valet", fontSize = 15.sp, special = true) {
                onBack()
                actions.onOpenApp()
            }
        }
        Spacer(Modifier.weight(1f))
        KeyRow { Key("Back to keys", fontSize = 15.sp, onTap = onBack) }
    }
}
