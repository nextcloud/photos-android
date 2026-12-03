/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.toColorInt
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.ColorSource
import com.nextcloud.photos.core.designsystem.NEXTCLOUD_BLUE
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.ColorMode
import com.nextcloud.photos.core.model.ThemeMode
import com.nextcloud.photos.core.network.sso.SsoAccounts
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var ssoAccounts: SsoAccounts

    /** An nc://login link from the intent, until the UI has shown it. */
    private var loginLink by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            val appViewModel: AppViewModel = hiltViewModel()
            val state by appViewModel.state.collectAsStateWithLifecycle()
            val settings by appViewModel.settings.collectAsStateWithLifecycle()
            val managed by appViewModel.managedConfiguration.collectAsStateWithLifecycle()
            LaunchedEffect(managed.disableScreenshots) {
                if (managed.disableScreenshots) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
            val serverColor = (state as? AppUiState.SignedIn)?.features?.themeColor?.let(::parseColorOrNull)
            PhotosTheme(
                darkTheme = when (settings.theme) {
                    ThemeMode.SYSTEM -> isSystemInDarkTheme()
                    ThemeMode.LIGHT -> false
                    ThemeMode.DARK -> true
                },
                serverColor = serverColor ?: NEXTCLOUD_BLUE,
                colorSource = if (settings.colors == ColorMode.DEVICE) ColorSource.DYNAMIC else ColorSource.SERVER,
            ) {
                PhotosApp(loginLink = loginLink, onLoginLinkConsumed = { loginLink = null }, viewModel = appViewModel)
            }
        }
    }

    @Deprecated("Android-SingleSignOn still returns its results through onActivityResult")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!ssoAccounts.onActivityResult(requestCode, resultCode, data, this)) {
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        val data = intent.data ?: return
        if (intent.action == Intent.ACTION_VIEW && data.scheme == LOGIN_SCHEME && data.host == LOGIN_HOST) {
            loginLink = data.toString()
        }
    }

    private fun parseColorOrNull(value: String): Int? = runCatching { value.toColorInt() }.getOrNull()

    private companion object {
        const val LOGIN_SCHEME = "nc"
        const val LOGIN_HOST = "login"
    }
}
