package com.jossephus.valet

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.core.util.Consumer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jossephus.valet.settings.ValetSettings
import com.jossephus.valet.ui.screens.Dictation.DictationScreen
import com.jossephus.valet.ui.screens.Dictation.DictationViewModel
import com.jossephus.valet.ui.screens.Models.ModelsScreen
import com.jossephus.valet.ui.screens.Onboarding.OnboardingScreen
import com.jossephus.valet.ui.screens.Settings.SettingsScreen
import com.jossephus.valet.ui.screens.readKeyboardStatus
import com.jossephus.valet.ui.theme.ValetTheme
import com.jossephus.valet.ui.theme.isDark

class MainActivity : ComponentActivity() {
    private val viewModel: DictationViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ValetSettings.read(this)
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        // People already set up from an older build go straight home.
        val onboarded =
            prefs.getBoolean(KEY_ONBOARDED, false) ||
                readKeyboardStatus(this).let { it.enabled && it.selected }
        val start =
            when {
                !onboarded -> Screen.Onboarding
                intent?.getStringExtra(EXTRA_SCREEN) == SCREEN_SETTINGS -> Screen.Settings
                else -> Screen.Home
            }
        val onEnableKeyboard = {
            startActivity(
                Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        val onPickKeyboard = {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        }
        setContent {
            val settings by ValetSettings.state.collectAsStateWithLifecycle()
            val dark = settings.theme.isDark()
            // enableEdgeToEdge's default follows the phone's dark mode; the app may override it,
            // so the status and navigation bar icons have to follow the chosen theme instead.
            LaunchedEffect(dark) {
                val bars =
                    if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            ValetTheme(darkTheme = dark) {
                var screen by rememberSaveable { mutableStateOf(start) }
                // The model list opens from home and from Settings; Back returns there.
                var modelsFrom by rememberSaveable { mutableStateOf(Screen.Home) }
                DisposableEffect(Unit) {
                    val listener =
                        Consumer<Intent> { request ->
                            if (
                                screen != Screen.Onboarding &&
                                    request.getStringExtra(EXTRA_SCREEN) == SCREEN_SETTINGS
                            ) {
                                screen = Screen.Settings
                            }
                        }
                    addOnNewIntentListener(listener)
                    onDispose { removeOnNewIntentListener(listener) }
                }
                when (screen) {
                    Screen.Onboarding ->
                        OnboardingScreen(
                            viewModel = viewModel,
                            onEnableKeyboard = onEnableKeyboard,
                            onPickKeyboard = onPickKeyboard,
                            onDone = {
                                prefs.edit { putBoolean(KEY_ONBOARDED, true) }
                                screen = Screen.Home
                            },
                        )
                    Screen.Home ->
                        DictationScreen(
                            viewModel = viewModel,
                            onEnableKeyboard = onEnableKeyboard,
                            onPickKeyboard = onPickKeyboard,
                            onChangeModel = {
                                modelsFrom = Screen.Home
                                screen = Screen.Models
                            },
                            onSettings = { screen = Screen.Settings },
                        )
                    Screen.Settings ->
                        SettingsScreen(
                            viewModel = viewModel,
                            onChangeModel = {
                                modelsFrom = Screen.Settings
                                screen = Screen.Models
                            },
                            onBack = { screen = Screen.Home },
                        )
                    Screen.Models -> ModelsScreen(viewModel, onBack = { screen = modelsFrom })
                }
            }
        }
    }

    private enum class Screen {
        Onboarding,
        Home,
        Settings,
        Models,
    }

    companion object {
        /** Opens a given screen; the keyboard uses it for its Settings key. */
        const val EXTRA_SCREEN = "screen"
        const val SCREEN_SETTINGS = "settings"
        private const val PREFS = "app"
        private const val KEY_ONBOARDED = "onboarded"
    }
}
