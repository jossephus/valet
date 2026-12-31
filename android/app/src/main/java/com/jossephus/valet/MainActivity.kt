package com.jossephus.valet

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.jossephus.valet.ui.screens.Dictation.DictationScreen
import com.jossephus.valet.ui.screens.Models.ModelsScreen
import com.jossephus.valet.ui.screens.Onboarding.OnboardingScreen
import com.jossephus.valet.ui.screens.Settings.SettingsScreen
import kotlinx.coroutines.flow.MutableSharedFlow
import com.jossephus.valet.ui.screens.readKeyboardStatus
import com.jossephus.valet.ui.screens.Dictation.DictationViewModel
import com.jossephus.valet.ui.theme.ValetTheme

class MainActivity : ComponentActivity() {
    private val viewModel: DictationViewModel by viewModels()

    private val micPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) viewModel.toggle()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        // People already set up from an older build go straight home.
        val keyboard = readKeyboardStatus(this)
        val onboarded = prefs.getBoolean(KEY_ONBOARDED, false) || (keyboard.enabled && keyboard.selected)
        val start = when {
            !onboarded -> Screen.Onboarding
            intent?.getStringExtra(EXTRA_SCREEN) == SCREEN_SETTINGS -> Screen.Settings
            else -> Screen.Home
        }
        val onEnableKeyboard = {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        val onPickKeyboard = { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        setContent {
            ValetTheme {
                var screen by rememberSaveable { mutableStateOf(start) }
                // The model list opens from home and from Settings; Back returns there.
                var modelsFrom by rememberSaveable { mutableStateOf(Screen.Home) }
                LaunchedEffect(Unit) { openSettings.collect { if (screen != Screen.Onboarding) screen = Screen.Settings } }
                when (screen) {
                    Screen.Onboarding -> OnboardingScreen(
                        viewModel = viewModel,
                        onEnableKeyboard = onEnableKeyboard,
                        onPickKeyboard = onPickKeyboard,
                        onDone = {
                            prefs.edit().putBoolean(KEY_ONBOARDED, true).apply()
                            screen = Screen.Home
                        },
                    )
                    Screen.Home -> DictationScreen(
                        viewModel = viewModel,
                        onMic = ::onMic,
                        onEnableKeyboard = onEnableKeyboard,
                        onPickKeyboard = onPickKeyboard,
                        onChangeModel = {
                            modelsFrom = Screen.Home
                            screen = Screen.Models
                        },
                        onSettings = { screen = Screen.Settings },
                    )
                    Screen.Settings -> SettingsScreen(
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

    private enum class Screen { Onboarding, Home, Settings, Models }

    /** The keyboard's "Settings" key, while the app is already open. */
    private val openSettings = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getStringExtra(EXTRA_SCREEN) == SCREEN_SETTINGS) openSettings.tryEmit(Unit)
    }

    private fun onMic() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            viewModel.toggle()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    companion object {
        /** Opens a given screen; the keyboard uses it for its Settings key. */
        const val EXTRA_SCREEN = "screen"
        const val SCREEN_SETTINGS = "settings"
        private const val PREFS = "app"
        private const val KEY_ONBOARDED = "onboarded"
    }
}
