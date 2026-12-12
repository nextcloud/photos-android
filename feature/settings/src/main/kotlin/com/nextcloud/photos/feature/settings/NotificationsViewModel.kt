/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.model.PushAvailability
import com.nextcloud.photos.core.model.PushRegistrationState
import com.nextcloud.photos.core.model.PushTransportKind
import com.nextcloud.photos.core.model.isDemo
import com.nextcloud.photos.core.notifications.AppNotifications
import com.nextcloud.photos.core.notifications.OnThisDayNotifications
import com.nextcloud.photos.core.notifications.PushCoordinator
import com.nextcloud.photos.core.notifications.PushRegistrations
import com.nextcloud.photos.core.notifications.PushTransport
import com.nextcloud.photos.core.notifications.daily.PhotoOfTheDayConfig
import com.nextcloud.photos.core.notifications.daily.PhotoOfTheDayScheduler
import com.nextcloud.photos.core.notifications.daily.PhotoOfTheDaySettings
import com.nextcloud.photos.core.notifications.onthisday.OnThisDayReminderScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** An account's line in Settings › Notifications. */
data class AccountPush(val label: String, val state: PushRegistrationState)

data class NotificationsUiState(
    /** The app may post notifications (permission on Android 13+, and not turned off in the system). */
    val allowed: Boolean = true,
    val transport: PushTransportKind = PushTransportKind.FIREBASE,
    val availability: PushAvailability = PushAvailability.Ready(),
    val canChooseProvider: Boolean = false,
    val accounts: List<AccountPush> = emptyList(),
    /**
     * The On this day notification for the account shown: the server's where it sends one, else the app's own
     * ([onThisDayOnDevice]); null without an account.
     */
    val onThisDay: Boolean? = null,
    /** The On this day switch is the app's own notification on this device (the server sends none). */
    val onThisDayOnDevice: Boolean = false,
    /** Turning on the app's own On this day notification was refused by the permission question. */
    val onThisDayDenied: Boolean = false,
    /** The app's own photo of the day (SPEC §8, as iOS §15.8.4), on this device. */
    val photoOfTheDay: PhotoOfTheDayConfig = PhotoOfTheDayConfig(),
    /** Turning on the photo of the day was refused by the permission question. */
    val photoOfTheDayDenied: Boolean = false,
)

/** Settings › Notifications (SPEC §7.21, §7.25). */
@HiltViewModel
class NotificationsViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val transport: PushTransport,
    registrations: PushRegistrations,
    private val onThisDay: OnThisDayNotifications,
    private val notifications: AppNotifications,
    private val coordinator: PushCoordinator,
    private val daily: PhotoOfTheDaySettings,
    private val dailyScheduler: PhotoOfTheDayScheduler,
    private val onThisDayReminder: OnThisDayReminderScheduler,
) : ViewModel() {

    private val allowed = MutableStateFlow(notifications.allowed())
    private val dailyDenied = MutableStateFlow(false)
    private val onThisDayDenied = MutableStateFlow(false)

    /** The server's switch where it sends the notification, else the app's own (second: on this device). */
    private val onThisDayOfCurrent = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) {
            flowOf(null)
        } else {
            combine(onThisDay.enabled(account.id), onThisDayReminder.enabled) { server, local ->
                server?.let { it to false } ?: (local to true)
            }
        }
    }

    private val pushState = combine(
        allowed,
        transport.availability,
        accounts.accounts,
        registrations.all,
        onThisDayOfCurrent,
    ) { allowed, availability, all, records, onThisDay ->
        NotificationsUiState(
            allowed = allowed,
            transport = transport.kind,
            availability = availability,
            canChooseProvider = transport.canChooseProvider,
            accounts = all.filterNot { it.isDemo }.map { account ->
                AccountPush(account.label, records[account.id]?.state ?: PushRegistrationState.PENDING)
            },
            onThisDay = onThisDay?.first,
            onThisDayOnDevice = onThisDay?.second == true,
        )
    }

    val state: StateFlow<NotificationsUiState> = combine(pushState, daily.config, dailyDenied, onThisDayDenied) {
            state,
            config,
            denied,
            onThisDayRefused,
        ->
        state.copy(photoOfTheDay = config, photoOfTheDayDenied = denied, onThisDayDenied = onThisDayRefused)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), NotificationsUiState())

    /** Back from the system settings or the permission question. */
    fun refresh() {
        allowed.value = notifications.allowed()
    }

    /**
     * Turns the On this day notification on or off: the server's where it sends one, else the app's own, where
     * [granted] is false when turning it on was refused by the permission question.
     */
    fun setOnThisDay(enabled: Boolean, granted: Boolean = true) {
        viewModelScope.launch {
            if (state.value.onThisDayOnDevice) {
                onThisDayDenied.value = enabled && !granted
                onThisDayReminder.setEnabled(enabled && granted)
            } else {
                accounts.currentAccount.first()?.let { onThisDay.set(it, enabled) }
            }
        }
    }

    /**
     * Turns the photo of the day on or off; [granted] is false when turning it on was refused by the permission
     * question (as iOS, the switch then stays off and says why).
     */
    fun setPhotoOfTheDay(enabled: Boolean, granted: Boolean = true) {
        dailyDenied.value = enabled && !granted
        viewModelScope.launch {
            daily.setEnabled(enabled && granted)
            dailyScheduler.reschedule()
        }
    }

    fun setPhotoOfTheDayTime(minutes: Int) {
        viewModelScope.launch {
            daily.setTime(minutes)
            dailyScheduler.reschedule()
        }
    }

    fun chooseProvider(activity: Activity) {
        transport.chooseProvider(activity) {
            viewModelScope.launch { coordinator.syncNow() }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
