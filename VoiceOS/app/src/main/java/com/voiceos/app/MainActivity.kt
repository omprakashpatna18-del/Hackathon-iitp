package com.voiceos.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import com.voiceos.app.data.remote.VoiceOsApiClient
import com.voiceos.app.data.repository.DefaultVoiceOsRepository
import com.voiceos.app.data.security.EncryptedApiTokenStore
import com.voiceos.app.data.security.EncryptedCredentialVault
import com.voiceos.app.navigation.VoiceOsNavigation
import com.voiceos.app.ui.VoiceOsViewModel
import com.voiceos.app.ui.VoiceOsViewModelFactory
import com.voiceos.app.ui.security.CredentialVaultViewModel
import com.voiceos.app.ui.security.CredentialVaultViewModelFactory
import com.voiceos.app.ui.theme.VoiceOSTheme

class MainActivity : FragmentActivity() {
    private val voiceOsViewModel: VoiceOsViewModel by viewModels {
        val apiClient = VoiceOsApiClient(
            baseUrl = BuildConfig.BACKEND_BASE_URL,
        )
        VoiceOsViewModelFactory(
            DefaultVoiceOsRepository(
                apiClient = apiClient,
                apiTokenStore = EncryptedApiTokenStore(applicationContext),
            ),
        )
    }
    private val credentialVaultViewModel: CredentialVaultViewModel by viewModels {
        CredentialVaultViewModelFactory(EncryptedCredentialVault(applicationContext))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContent {
            VoiceOSTheme {
                VoiceOsNavigation(
                    viewModel = voiceOsViewModel,
                    credentialVaultViewModel = credentialVaultViewModel,
                )
            }
        }
    }
}
