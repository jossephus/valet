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
        accent = Color(0xFF3FA86B),
        onAccent = Color(0xFFFFFFFF),
        recording = Color(0xFFE5484D),
    )

val LightValetColors =
    ValetColors(
        background = Color(0xFFE4E6EA),
        surface = Color(0xFFFFFFFF),
        key = Color(0xFFFFFFFF),
        keyPressed = Color(0xFFC4C9D1),
        keySpecial = Color(0xFFCDD1D8),
        text = Color(0xFF1B1F24),
        textMuted = Color(0xFF6B7280),
        accent = Color(0xFF2E8B57),
        onAccent = Color(0xFFFFFFFF),
        recording = Color(0xFFD93036),
    )

val LocalValetColors = staticCompositionLocalOf { DarkValetColors }
