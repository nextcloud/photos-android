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
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.biometric.AuthenticationRequest
import androidx.biometric.AuthenticationRequest.Biometric
import androidx.biometric.AuthenticationResult
import androidx.biometric.compose.rememberAuthenticationLauncher
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nextcloud.photos.core.designsystem.StateAction
import com.nextcloud.photos.core.designsystem.StateMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether a locked screen (the Archive, Recently deleted) shows its content. */
enum class LockState {
    /** Asking or waiting for the user to unlock. */
    LOCKED,

    UNLOCKED,

    /** The device has no screen lock, so nothing can prove who holds it: the content stays hidden. */
    NO_SCREEN_LOCK,
}

/**
 * Keeps a screen unlocked across configuration changes, never across the app going to the background (SPEC §7.13,
 * as iOS: the Archive "re-locks when the app goes to background").
 */
class DeviceLockViewModel : ViewModel() {
    private val _state = MutableStateFlow(LockState.LOCKED)
    val state: StateFlow<LockState> = _state.asStateFlow()

    /** Whether the prompt was shown once for this screen; afterwards the user asks with "Unlock". */
    var prompted: Boolean = false

    fun unlocked() {
        _state.value = LockState.UNLOCKED
    }

    fun lock() {
        _state.value = LockState.LOCKED
    }

    fun noScreenLock() {
        _state.value = LockState.NO_SCREEN_LOCK
    }
}

/**
 * Shows [content] only after the user proved they hold the device (SPEC §7.13, §7.14): BiometricPrompt with the
 * device's PIN, pattern or password allowed, every time the screen opens, independent of an app lock; it locks again
 * when the app goes to the background. Opening asks at once; when the prompt is dismissed, "Unlock" asks again.
 *
 * @param reason the prompt's title, e.g. "Show archived photos"
 * @param lockedTitle what the locked screen says, e.g. "Archive is locked"
 * @param locked the screen around the locked state (its top bar with the way back)
 */
@Composable
fun DeviceLockGate(
    reason: String,
    lockedTitle: String,
    modifier: Modifier = Modifier,
    locked: @Composable (content: @Composable () -> Unit) -> Unit = { it() },
    content: @Composable () -> Unit,
) {
    val lock: DeviceLockViewModel = viewModel()
    val state by lock.state.collectAsState()
    val context = LocalContext.current
    val launcher = rememberAuthenticationLauncher { result ->
        if (result is AuthenticationResult.Success) lock.unlocked()
    }
    val prompt = {
        if (isDeviceSecure(context)) {
            launcher.launch(
                AuthenticationRequest.biometricRequest(reason, Biometric.Fallback.DeviceCredential) {
                    setIsConfirmationRequired(false)
                },
            )
        } else {
            lock.noScreenLock()
        }
    }
    // In the background: locked again. Back from the settings with a screen lock now: ask.
    val activity = LocalActivity.current as? LifecycleOwner
    val currentPrompt by rememberUpdatedState(prompt)
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            when {
                event == Lifecycle.Event.ON_STOP && lock.state.value == LockState.UNLOCKED -> lock.lock()

                event == Lifecycle.Event.ON_START && lock.state.value == LockState.NO_SCREEN_LOCK &&
                    isDeviceSecure(context) -> {
                    lock.lock()
                    currentPrompt()
                }
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        if (!lock.prompted) {
            lock.prompted = true
            prompt()
        }
    }
    when (state) {
        LockState.UNLOCKED -> {
            HiddenInRecents()
            content()
        }

        LockState.LOCKED -> locked {
            LockedMessage(lockedTitle, modifier, StateAction(stringResource(R.string.lock_unlock), prompt))
        }

        LockState.NO_SCREEN_LOCK -> locked {
            LockedMessage(
                lockedTitle,
                modifier,
                StateAction(stringResource(R.string.lock_set_up)) {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                },
                message = stringResource(R.string.lock_needs_screen_lock),
            )
        }
    }
}

/** While shown, the app's picture in the recent apps is blank (as iOS's privacy cover for the Archive). */
@Composable
fun HiddenInRecents() {
    val activity = LocalActivity.current
    DisposableEffect(activity) {
        if (activity == null ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        ) {
            return@DisposableEffect onDispose {}
        }
        activity.setRecentsScreenshotEnabled(false)
        onDispose { activity.setRecentsScreenshotEnabled(true) }
    }
}

/** Calls [onClose] when the app goes to the background, for screens of a locked place (an archived photo). */
@Composable
fun CloseInBackground(onClose: () -> Unit) {
    val activity = LocalActivity.current as? LifecycleOwner
    val close by rememberUpdatedState(onClose)
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) close() }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
}

/** The locked state: a padlock, what is locked and how to open it. */
@Composable
fun LockedMessage(title: String, modifier: Modifier = Modifier, action: StateAction? = null, message: String? = null) {
    StateMessage(icon = Icons.Outlined.Lock, title = title, modifier = modifier, message = message, action = action)
}

private fun isDeviceSecure(context: Context): Boolean =
    context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
