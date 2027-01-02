package com.jossephus.valet.ui.keyboard

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jossephus.valet.settings.AmharicLayout

internal val RowHeight = 50.dp
internal val RowGap = 9.dp
private val KeyGap = 5.dp

/** The picker needs a fifth row (vowel forms), so its rows are a little shorter and closer. */
internal val PickerRowHeight = 44.dp
internal val PickerRowGap = 7.dp

@Composable
internal fun KeyGrid(
    page: KeyboardPage,
    amharic: Boolean,
    shift: ShiftState,
    enterLabel: String,
    actions: KeyboardActions,
    onPage: (KeyboardPage) -> Unit,
) {
    val rows =
        when (page) {
            KeyboardPage.Symbols -> Layouts.symbols
            KeyboardPage.MoreSymbols ->
                if (amharic) Layouts.moreSymbols.take(2) + listOf(Layouts.geezSymbols)
                else Layouts.moreSymbols
            else -> Layouts.letters
        }
    val upper = page == KeyboardPage.Letters && shift != ShiftState.Off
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
                KeyboardPage.Letters ->
                    Key(
                        label = if (shift == ShiftState.Locked) "⇪" else "⇧",
                        weight = 1.5f,
                        special = true,
                        highlighted = shift != ShiftState.Off,
                        onTap = actions::onShift,
                    )
                KeyboardPage.Symbols ->
                    Key("=\\<", weight = 1.5f, special = true, fontSize = 15.sp) {
                        onPage(KeyboardPage.MoreSymbols)
                    }
                else ->
                    Key("?123", weight = 1.5f, special = true, fontSize = 15.sp) {
                        onPage(KeyboardPage.Symbols)
                    }
            }
            rows[2].forEach { CharacterKey(it, upper, actions) }
            Key(
                "⌫",
                weight = 1.5f,
                special = true,
                fontSize = 20.sp,
                repeat = true,
                onTap = actions::onBackspace,
            )
        }
        BottomRow(
            amharic,
            enterLabel,
            actions,
            onLetters = page == KeyboardPage.Letters,
            onPage = onPage,
        )
    }
}

/**
 * Amharic by syllable, as on fyn ግዕዝ: tap a consonant to type its first form, then pick another
 * vowel form from the top row, which otherwise holds Ge'ez punctuation.
 */
@Composable
internal fun SyllableGrid(
    pending: Char?,
    enterLabel: String,
    actions: KeyboardActions,
    onPage: (KeyboardPage) -> Unit,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(PickerRowGap)) {
        KeyRow {
            if (pending != null) {
                val forms = Ethiopic.forms(pending)
                forms.forEach { form ->
                    Key(
                        form,
                        special = true,
                        bubble = true,
                        fontSize = if (forms.size > 8) 18.sp else 22.sp,
                    ) {
                        actions.onSyllableForm(form)
                    }
                }
            } else {
                Layouts.geezPunctuation.forEach { mark ->
                    Key(mark, special = true, bubble = true) { actions.onText(mark) }
                }
            }
        }
        KeyRow { Layouts.syllables[0].forEach { SyllableKey(it, actions) } }
        KeyRow { Layouts.syllables[1].forEach { SyllableKey(it, actions) } }
        KeyRow {
            Layouts.syllables[2].forEach { SyllableKey(it, actions) }
            Key(
                "⌫",
                weight = 3f,
                special = true,
                fontSize = 20.sp,
                repeat = true,
                onTap = actions::onBackspace,
            )
        }
        BottomRow(true, enterLabel, actions, onLetters = true, onPage = onPage)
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
    amharic: Boolean,
    enterLabel: String,
    actions: KeyboardActions,
    onLetters: Boolean,
    onPage: (KeyboardPage) -> Unit,
) {
    val comma = if (amharic) "፣" else ","
    val stop = if (amharic) "።" else "."
    KeyRow {
        if (onLetters) {
            Key("?123", weight = 1.5f, special = true, fontSize = 15.sp) {
                onPage(KeyboardPage.Symbols)
            }
        } else {
            Key(if (amharic) "ሀሁ" else "ABC", weight = 1.5f, special = true, fontSize = 15.sp) {
                onPage(KeyboardPage.Letters)
            }
        }
        Key(
            comma,
            special = true,
            hint = if (amharic) "፤" else null,
            onLongPress = if (amharic) ({ actions.onText("፤") }) else null,
        ) {
            actions.onText(comma)
        }
        // Names the language a tap switches to.
        Key(
            if (amharic) "EN" else "አማ",
            special = true,
            fontSize = 15.sp,
            onTap = actions::onToggleLanguage,
        )
        Key("\u263A\uFE0E", special = true, fontSize = 24.sp) { onPage(KeyboardPage.Emoji) }
        Key(
            if (amharic) "አማርኛ" else "English",
            weight = 3f,
            fontSize = 15.sp,
            onLongPress = actions::onPickKeyboard,
            onTap = actions::onSpace,
        )
        Key(
            stop,
            special = true,
            hint = if (amharic) "፡" else null,
            onLongPress = if (amharic) ({ actions.onText("፡") }) else null,
        ) {
            actions.onText(stop)
        }
        Key(enterLabel, weight = 1.5f, special = true, fontSize = 24.sp, onTap = actions::onEnter)
    }
}

/** A row that takes an equal share of its page's height. */
@Composable
internal fun ColumnScope.KeyRow(content: @Composable RowScope.() -> Unit) {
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
internal fun EmojiPanel(actions: KeyboardActions, onBack: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(RowGap)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(8),
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            items(Layouts.emoji) { emoji ->
                Box(
                    contentAlignment = Alignment.Center,
                    modifier =
                        Modifier.height(44.dp).clip(RoundedCornerShape(6.dp)).clickable {
                            actions.onText(emoji)
                        },
                ) {
                    BasicText(emoji, style = TextStyle(fontSize = 24.sp))
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(RowHeight),
            horizontalArrangement = Arrangement.spacedBy(KeyGap),
        ) {
            Key("ABC", weight = 1.5f, special = true, fontSize = 15.sp, onTap = onBack)
            Key("space", weight = 5f, fontSize = 15.sp, onTap = actions::onSpace)
            Key(
                "⌫",
                weight = 1.5f,
                special = true,
                fontSize = 20.sp,
                repeat = true,
                onTap = actions::onBackspace,
            )
        }
    }
}

@Composable
internal fun MenuPanel(amharicLayout: AmharicLayout, actions: KeyboardActions, onBack: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(RowGap), modifier = Modifier.fillMaxSize()) {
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
            val layout =
                when (amharicLayout) {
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
