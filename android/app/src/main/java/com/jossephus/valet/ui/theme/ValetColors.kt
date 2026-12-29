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
        background = Color(0xFF14161A),
        surface = Color(0xFF1E2127),
        key = Color(0xFF2B2F37),
        keyPressed = Color(0xFF454B57),
        keySpecial = Color(0xFF22252C),
        text = Color(0xFFECEFF4),
        textMuted = Color(0xFF8C93A1),
        accent = Color(0xFF3FA86B),
        onAccent = Color(0xFFFFFFFF),
        recording = Color(0xFFE5484D),
    )

val LightValetColors =
    ValetColors(
        background = Color(0xFFF3F4F6),
        surface = Color(0xFFFFFFFF),
        key = Color(0xFFFFFFFF),
        keyPressed = Color(0xFFD5D9E0),
        keySpecial = Color(0xFFDDE1E7),
        text = Color(0xFF1B1F24),
        textMuted = Color(0xFF6B7280),
        accent = Color(0xFF2E8B57),
        onAccent = Color(0xFFFFFFFF),
        recording = Color(0xFFD93036),
    )

val LocalValetColors = staticCompositionLocalOf { DarkValetColors }
