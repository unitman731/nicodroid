package org.nicotine_plus.nicodroid

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import org.nicotine_plus.nicodroid.protocol.SlskClient
import org.nicotine_plus.nicodroid.service.SlskForegroundService
import org.nicotine_plus.nicodroid.ui.MainScreen
import org.nicotine_plus.nicodroid.ui.theme.NicodroidTheme

class MainActivity : ComponentActivity() {
    private val permsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results[Manifest.permission.READ_MEDIA_AUDIO] == true) {
            SlskClient.scanDownloadsFolder()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val toRequest = mutableListOf<String>()
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                toRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                toRequest.add(Manifest.permission.READ_MEDIA_AUDIO)
            }
            if (toRequest.isNotEmpty()) {
                permsLauncher.launch(toRequest.toTypedArray())
            }
        }
        SlskClient.init(applicationContext)
        startForegroundService(Intent(this, SlskForegroundService::class.java))

        setContent {
            val state by SlskClient.state.collectAsState()
            NicodroidTheme(mode = state.config.themeMode) {
                MainScreen(state = state)
            }
        }
    }
}
