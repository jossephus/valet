package com.jossephus.valet.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.jossephus.valet.settings.ThemeMode

object ValetTheme {
    val colors: ValetColors
        @Composable get() = LocalValetColors.current

    /** Whether the dark palette is showing, whichever way it was chosen. */
    val dark: Boolean
        @Composable get() = LocalValetColors.current == DarkValetColors
}

/** The saved choice; [ThemeMode.System] follows the phone's dark mode as it changes. */
@Composable
fun ThemeMode.isDark(): Boolean =
    when (this) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }

@Composable
fun ValetTheme(theme: ThemeMode, content: @Composable () -> Unit) =
    ValetTheme(darkTheme = theme.isDark(), content = content)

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
