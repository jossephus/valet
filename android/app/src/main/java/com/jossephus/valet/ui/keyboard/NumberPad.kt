package com.jossephus.valet.ui.keyboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp

/**
 * Digits in a phone-style 3×3 grid with a column of ⌫, space, enter and the letters switch on the
 * right. The bottom row around 0 depends on [field]: sign and decimal point for numbers, * # for
 * phones, / : for dates and times.
 */
@Composable
internal fun NumberPad(
    field: FieldKind,
    amharic: Boolean,
    enterLabel: String,
    actions: KeyboardActions,
    onPage: (KeyboardPage) -> Unit,
) {
    val side = Layouts.numberPadSides(field)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(RowGap)) {
        KeyRow {
            Layouts.digits[0].forEach { PadKey(it, actions) }
            Key(
                "⌫",
                weight = ActionWeight,
                special = true,
                fontSize = 20.sp,
                repeat = true,
                onTap = actions::onBackspace,
            )
        }
        KeyRow {
            Layouts.digits[1].forEach { PadKey(it, actions) }
            Key("␣", weight = ActionWeight, special = true, onTap = actions::onSpace)
        }
        KeyRow {
            Layouts.digits[2].forEach { PadKey(it, actions) }
            Key(
                enterLabel,
                weight = ActionWeight,
                special = true,
                fontSize = 24.sp,
                onTap = actions::onEnter,
            )
        }
        KeyRow {
            PadKey(side.first, actions)
            PadKey(Layouts.zero(field), actions)
            PadKey(side.second, actions)
            Key(
                if (amharic) "ሀሁ" else "ABC",
                weight = ActionWeight,
                special = true,
                fontSize = 15.sp,
            ) {
                onPage(KeyboardPage.Letters)
            }
        }
    }
}

/** A digit-sized key, or a gap where the field takes nothing there (no sign, say). */
@Composable
private fun RowScope.PadKey(key: CharKey?, actions: KeyboardActions) {
    if (key == null) {
        Spacer(Modifier.weight(DigitWeight))
        return
    }
    Key(
        label = key.label,
        weight = DigitWeight,
        hint = key.hint,
        fontSize = 24.sp,
        onLongPress = key.hint?.let { hint -> { actions.onText(hint) } },
        onTap = { actions.onText(key.label) },
    )
}

// Digits get most of the width; the action column stays narrower, as on a phone dialer.
private const val DigitWeight = 1.4f
private const val ActionWeight = 1f
