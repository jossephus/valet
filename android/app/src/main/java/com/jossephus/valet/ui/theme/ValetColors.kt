package com.jossephus.valet.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class ValetColors(
    val background: Color,
    val surface: Color,
    val key: Color,
    val keyPressed: Color,
    val keySpecial: Color,
    val text: Color,
    val textMuted: Color,
    val accent: Color,
    /** A pale wash of [accent]: pressed keys, chips, avatars. */
    val accentTint: Color,
    val onAccent: Color,
    val recording: Color,
)

val DarkValetColors =
    ValetColors(
        background = Color(0xFF1B1D22),
        surface = Color(0xFF23262C),
        key = Color(0xFF2F323A),
        keyPressed = Color(0xFF4D525D),
        keySpecial = Color(0xFF3C4049),
        text = Color(0xFFECEFF4),
        textMuted = Color(0xFF8C93A1),
        accent = Color(0xFF4FA374),
        accentTint = Color(0xFF233A2D),
        onAccent = Color(0xFFFFFFFF),
        recording = Color(0xFFE5484D),
    )

/** "Alpine": snow keys on a frost tray, one evergreen accent (see the Wereket board). */
val LightValetColors =
    ValetColors(
        background = Color(0xFFEEF1EF),
        surface = Color(0xFFFFFFFF),
        key = Color(0xFFFFFFFF),
        keyPressed = Color(0xFFCFE0D5),
        keySpecial = Color(0xFFDCE2DE),
        text = Color(0xFF14181B),
        textMuted = Color(0xFF5D666E),
        accent = Color(0xFF1E5B3A),
        accentTint = Color(0xFFE3EEE7),
        onAccent = Color(0xFFFFFFFF),
        recording = Color(0xFFD4343A),
    )

val LocalValetColors = staticCompositionLocalOf { DarkValetColors }
