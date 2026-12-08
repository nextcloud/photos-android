/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.biometric.AuthenticationRequest
import androidx.biometric.AuthenticationRequest.Biometric
import androidx.biometric.AuthenticationResult
import androidx.biometric.compose.rememberAuthenticationLauncher
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.nextcloud.photos.core.data.applock.AppLock
import com.nextcloud.photos.core.designsystem.StateAction
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.AppLockStatus

/**
 * Proves that the user holds the device: BiometricPrompt with strong biometrics or the device's PIN, pattern or
 * password (SPEC §7.25). Tests provide a fake through [LocalDeviceAuthenticator].
 */
interface DeviceAuthenticator {
    /** Whether the device has a screen lock; without one nothing can prove who holds it. */
    fun isAvailable(context: Context): Boolean

    /** A prompt titled [title]; [onResult] learns whether it succeeded. */
    @Composable
    fun rememberPrompt(title: String, onResult: (Boolean) -> Unit): () -> Unit
}

/** AndroidX Biometric: `BIOMETRIC_STRONG | DEVICE_CREDENTIAL`. */
object BiometricAuthenticator : DeviceAuthenticator {
    override fun isAvailable(context: Context): Boolean =
        context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    @Composable
    override fun rememberPrompt(title: String, onResult: (Boolean) -> Unit): () -> Unit {
        val result by rememberUpdatedState(onResult)
        val launcher = rememberAuthenticationLauncher { result(it is AuthenticationResult.Success) }
        return remember(launcher, title) {
            {
                launcher.launch(
                    AuthenticationRequest.biometricRequest(title, Biometric.Fallback.DeviceCredential) {
                        setMinStrength(Biometric.Strength.Class3())
                        setIsConfirmationRequired(false)
                    },
                )
            }
        }
    }
}

val LocalDeviceAuthenticator = staticCompositionLocalOf<DeviceAuthenticator> { BiometricAuthenticator }

/**
 * A prompt that tells [appLock] while it runs, so the device's PIN screen does not count as leaving the app, and that
 * unlocks the app when it succeeds.
 */
@Composable
fun rememberAppLockPrompt(appLock: AppLock, title: String, onResult: (Boolean) -> Unit = {}): () -> Unit {
    val result by rememberUpdatedState(onResult)
    val prompt = LocalDeviceAuthenticator.current.rememberPrompt(title) { success ->
        appLock.authenticationFinished(success)
        result(success)
    }
    return remember(prompt, appLock) {
        {
            appLock.authenticationStarted()
            prompt()
        }
    }
}

/**
 * Shows [content] only while the app is unlocked (SPEC §7.25, §12): every activity's content goes through here, so
 * links, notifications, Quick Settings, the share target and "Open with" wait for the unlock. While locked, [content]
 * is not composed at all (also no dialog or sheet of it shows); its saved state (navigation, scroll positions) comes
 * back after the unlock.
 */
@Composable
fun AppLockGate(appLock: AppLock, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val status by appLock.status.collectAsState()
    val states = rememberSaveableStateHolder()
    when (status) {
        AppLockStatus.LOADING -> Surface(modifier.fillMaxSize()) {}
        AppLockStatus.LOCKED -> AppLockScreen(appLock, modifier)
        AppLockStatus.UNLOCKED -> states.SaveableStateProvider(CONTENT_KEY) { content() }
    }
}

/**
 * The locked app: asks at once when it shows and each time the app comes back; when the prompt was dismissed, "Unlock"
 * asks again. Without a screen lock on the device it stays locked and offers to set one.
 */
@Composable
fun AppLockScreen(appLock: AppLock, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val authenticator = LocalDeviceAuthenticator.current
    var secure by remember { mutableStateOf(authenticator.isAvailable(context)) }
    var asked by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val prompt = rememberAppLockPrompt(appLock, stringResource(R.string.app_lock_prompt_title)) { asking = false }
    val ask = {
        asked = true
        asking = true
        prompt()
    }
    LifecycleResumeEffect(Unit) {
        secure = authenticator.isAvailable(context)
        if (secure && !asked && !asking) ask()
        onPauseOrDispose {}
    }
    // Back in the app later: ask again by itself (not when the prompt's own PIN screen covered the app).
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (!asking) asked = false }
    AppLockContent(
        secure = secure,
        onUnlock = ask,
        onSetScreenLock = {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        },
        modifier = modifier,
    )
}

/** What the locked app shows: a padlock, and "Unlock" or, without a screen lock on the device, "Set screen lock". */
@Composable
fun AppLockContent(secure: Boolean, onUnlock: () -> Unit, onSetScreenLock: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxSize().testTag(APP_LOCK_TAG)) {
        if (secure) {
            StateMessage(
                icon = Icons.Outlined.Lock,
                title = stringResource(R.string.app_lock_locked),
                message = stringResource(R.string.app_lock_locked_message),
                action = StateAction(stringResource(R.string.lock_unlock), onUnlock),
            )
        } else {
            StateMessage(
                icon = Icons.Outlined.Lock,
                title = stringResource(R.string.app_lock_locked),
                message = stringResource(R.string.app_lock_needs_screen_lock),
                action = StateAction(stringResource(R.string.lock_set_up), onSetScreenLock),
            )
        }
    }
}

/** The locked screen's test tag (Robolectric and emulator tests). */
const val APP_LOCK_TAG = "appLock"

private const val CONTENT_KEY = "unlocked"
