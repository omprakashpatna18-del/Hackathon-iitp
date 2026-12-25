package com.voiceos.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.voiceos.app.data.remote.VoiceOsApiClient
import com.voiceos.app.data.repository.DefaultVoiceOsRepository
import com.voiceos.app.navigation.VoiceOsNavigation
import com.voiceos.app.ui.VoiceOsViewModel
import com.voiceos.app.ui.VoiceOsViewModelFactory
import com.voiceos.app.ui.theme.VoiceOSTheme

class MainActivity : ComponentActivity() {
    private val voiceOsViewModel: VoiceOsViewModel by viewModels {
        val apiClient = VoiceOsApiClient(
            baseUrl = BuildConfig.BACKEND_BASE_URL,
            apiToken = BuildConfig.BACKEND_API_TOKEN,
        )
        VoiceOsViewModelFactory(DefaultVoiceOsRepository(apiClient))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VoiceOSTheme {
                VoiceOsNavigation(viewModel = voiceOsViewModel)
            }
        }
    }
}
