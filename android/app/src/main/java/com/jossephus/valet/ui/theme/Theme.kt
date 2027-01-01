package com.jossephus.valet.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

object ValetTheme {
    val colors: ValetColors
        @Composable get() = LocalValetColors.current
}

@Composable
fun ValetTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (darkTheme) DarkValetColors else LightValetColors
    CompositionLocalProvider(
        LocalValetColors provides colors,
        LocalTextSelectionColors provides
            TextSelectionColors(colors.accent, colors.accent.copy(alpha = 0.3f)),
        content = content,
    )
}
