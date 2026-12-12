/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos

import android.content.Intent
import android.os.Bundle
import android.service.quicksettings.TileService
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.MotionEvent
import android.view.Window
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.graphics.toColorInt
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.nextcloud.photos.core.backup.BackupIntents
import com.nextcloud.photos.core.data.applock.AppLock
import com.nextcloud.photos.core.data.demo.DemoLibrary
import com.nextcloud.photos.core.designsystem.ColorSource
import com.nextcloud.photos.core.designsystem.NEXTCLOUD_BLUE
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.links.DeepLink
import com.nextcloud.photos.core.domain.links.DeepLinks
import com.nextcloud.photos.core.domain.sharing.PublicAlbumLinks
import com.nextcloud.photos.core.domain.shortcuts.AssistantFeature
import com.nextcloud.photos.core.domain.shortcuts.AssistantFeatures
import com.nextcloud.photos.core.model.ColorMode
import com.nextcloud.photos.core.model.ThemeMode
import com.nextcloud.photos.core.network.sso.SsoAccounts
import com.nextcloud.photos.core.ui.AppLockGate
import com.nextcloud.photos.core.ui.HardwareKeys
import com.nextcloud.photos.core.ui.LocalHardwareKeys
import com.nextcloud.photos.demo.DemoLaunch
import com.nextcloud.photos.demo.LocalComposeGrid
import com.nextcloud.photos.shortcuts.BackUpNow
import com.nextcloud.photos.shortcuts.ShortcutIntents
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var ssoAccounts: SsoAccounts

    @Inject
    lateinit var demoLibrary: DemoLibrary

    @Inject
    lateinit var appLock: AppLock

    @Inject
    lateinit var backUpNow: BackUpNow

    /** Benchmark builds: the Compose grid instead of the RecyclerView (SPEC §13, [DemoLaunch]). */
    private var composeGrid by mutableStateOf(false)

    /** An nc://login link from the intent, until the UI has shown it. */
    private var loginLink by mutableStateOf<String?>(null)

    /** An nc-photos:// link (SPEC §4.6) from a widget or another app, until the UI has opened it. */
    private var deepLink by mutableStateOf<String?>(null)

    /** What the assistant asked to open by its name (App Actions, SPEC §7.23), until the UI has opened it. */
    private var assistantName by mutableStateOf<String?>(null)

    /** A backup notification or the Quick Settings tiles' long press asks for the backup screen (SPEC §7.18.6). */
    private var openBackup by mutableStateOf(false)

    /** Keyboard shortcuts of the screen on top (SPEC §6.6). */
    private val hardwareKeys = HardwareKeys()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        routeHardwareKeys()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            val appViewModel: AppViewModel = hiltViewModel()
            val state by appViewModel.state.collectAsStateWithLifecycle()
            val settings by appViewModel.settings.collectAsStateWithLifecycle()
            val managed by appViewModel.managedConfiguration.collectAsStateWithLifecycle()
            SecureWindow(window, managed.disableScreenshots, appLock)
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
                CompositionLocalProvider(
                    LocalHardwareKeys provides hardwareKeys,
                    LocalComposeGrid provides composeGrid,
                ) {
                    // The benchmarks find Compose elements by their test tags (SPEC §13).
                    val modifier = if (BuildConfig.DEMO_MODE) {
                        Modifier.semantics { testTagsAsResourceId = true }
                    } else {
                        Modifier
                    }
                    // Links, notifications and the Quick Settings tiles' long press wait for the unlock (SPEC §7.25).
                    AppLockGate(appLock) {
                        PhotosApp(
                            loginLink = loginLink,
                            onLoginLinkConsumed = { loginLink = null },
                            openBackup = openBackup,
                            onOpenBackupConsumed = { openBackup = false },
                            deepLink = deepLink,
                            assistantName = assistantName,
                            onDeepLinkConsumed = {
                                deepLink = null
                                assistantName = null
                            },
                            viewModel = appViewModel,
                            modifier = modifier,
                        )
                    }
                }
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

    /**
     * Shortcuts reach the screen on top before the views, without a focused view, and Ctrl with the scroll wheel
     * zooms (SPEC §6.6). The window's callback is wrapped, as AppCompat does, because ComponentActivity's
     * dispatchKeyEvent is restricted.
     */
    private fun routeHardwareKeys() {
        val activity = window.callback
        window.callback = object : Window.Callback by activity {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean =
                hardwareKeys.dispatch(event, textFocused = currentFocus is EditText) || activity.dispatchKeyEvent(event)

            override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
                hardwareKeys.dispatchGenericMotion(event) || activity.dispatchGenericMotionEvent(event)

            // Default methods of Window.Callback, passed on explicitly to the activity.
            override fun onProvideKeyboardShortcuts(
                data: MutableList<KeyboardShortcutGroup>,
                menu: Menu?,
                deviceId: Int,
            ) = activity.onProvideKeyboardShortcuts(data, menu, deviceId)

            override fun onPointerCaptureChanged(hasCapture: Boolean) = activity.onPointerCaptureChanged(hasCapture)
        }
    }

    /** The list the system shows for Meta+/ (keyboard shortcut helper). */
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        data += hardwareKeys.keyboardShortcutGroups()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        DemoLaunch.from(intent)?.let { demo ->
            composeGrid = demo.composeGrid
            demo.items?.let { count -> lifecycleScope.launch { demoLibrary.open(count) } }
        }
        if (intent.action == BackupIntents.OPEN_BACKUP || intent.action == TileService.ACTION_QS_TILE_PREFERENCES) {
            openBackup = true
        }
        if (intent.action == ShortcutIntents.BACK_UP_NOW) startBackup()
        if (intent.action == ShortcutIntents.OPEN_FEATURE) {
            intent.getStringExtra(ShortcutIntents.EXTRA_FEATURE)?.let(::openFeature)
        }
        val data = intent.data ?: return
        if (intent.action == Intent.ACTION_VIEW && data.scheme == LOGIN_SCHEME && data.host == LOGIN_HOST) {
            loginLink = data.toString()
        }
        // nc-photos:// links, and a public album's web link (SH-6); the manifest lets only those through.
        val appLink = data.scheme.equals(DeepLinks.SCHEME, ignoreCase = true) ||
            PublicAlbumLinks.parse(data.toString()) != null
        if (intent.action == Intent.ACTION_VIEW && appLink) deepLink = data.toString()
    }

    /**
     * The launcher shortcut's and the assistant's "Back up now" (SPEC §7.23): a run starts at once (backup is not
     * locked, SPEC §7.25) and the backup screen opens, which says why when backup is off.
     */
    private fun startBackup() {
        openBackup = true
        lifecycleScope.launch { backUpNow() }
    }

    /** "Open <feature> in Nextcloud Photos" (App Actions, SPEC §7.23). */
    private fun openFeature(name: String) {
        when (AssistantFeatures.match(name, ShortcutIntents.featureNames(this))) {
            AssistantFeature.SEARCH -> deepLink = DeepLinks.url(DeepLink.Search(""))
            AssistantFeature.ON_THIS_DAY -> deepLink = DeepLinks.url(DeepLink.OnThisDay())
            AssistantFeature.BACK_UP -> startBackup()
            null -> assistantName = name
        }
    }

    private fun parseColorOrNull(value: String): Int? = runCatching { value.toColorInt() }.getOrNull()

    private companion object {
        const val LOGIN_SCHEME = "nc"
        const val LOGIN_HOST = "login"
    }
}
