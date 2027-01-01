package com.jossephus.valet.ui.permission

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/**
 * Translucent, UI-less activity the keyboard launches to ask for RECORD_AUDIO, since an
 * InputMethodService can't request runtime permissions itself.
 */
class MicPermissionActivity : ComponentActivity() {
    private val request =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val message =
                if (granted) "Microphone allowed. Tap 🎤 to dictate."
                else "Valet needs the microphone for voice typing."
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            finish()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        ) {
            finish()
        } else if (savedInstanceState == null) {
            request.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}
