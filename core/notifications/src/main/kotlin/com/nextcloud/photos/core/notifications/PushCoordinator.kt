/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications

import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.PushAvailability
import com.nextcloud.photos.core.model.isDemo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Keeps push registered (SPEC §7.21): at app start, when push becomes available (a distributor was chosen) and when
 * accounts come or go, every account is brought up to date; each registration is only sent again when something
 * changed (the token, the endpoint) or it failed before.
 */
@Singleton
class PushCoordinator @Inject constructor(
    private val transport: PushTransport,
    private val accounts: AccountRepository,
    private val notifications: AppNotifications,
) {
    fun start(scope: CoroutineScope) {
        notifications.createChannels()
        scope.launch {
            combine(accounts.accounts, transport.availability) { all, availability -> all to availability }
                .distinctUntilChanged()
                .collectLatest { (all, availability) ->
                    if (availability is PushAvailability.Ready) sync(all)
                }
        }
    }

    /** Registers again now, for example with a newly chosen distributor. */
    suspend fun syncNow() {
        if (transport.availability.value is PushAvailability.Ready) sync(accounts.accounts.first())
    }

    private suspend fun sync(all: List<Account>) {
        try {
            transport.sync(all.filterNot { it.isDemo })
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            PhotosLog.w(TAG, "Push registration failed", e)
        }
    }

    private companion object {
        const val TAG = "PushCoordinator"
    }
}

/**
 * Removing an account unregisters its push (server, push proxy or distributor), deletes its key and registration and
 * removes its notifications (SPEC §4.3). Runs while the account's credentials are still there.
 */
class PushAccountCleanup @Inject constructor(
    // Providers: the account repository runs every cleanup, and the transport needs the repository.
    private val transport: Provider<PushTransport>,
    private val accounts: Provider<AccountRepository>,
    private val registrations: PushRegistrations,
    private val notifications: AppNotifications,
) : AccountCleanup {
    override suspend fun cleanUp(accountId: AccountId) {
        accounts.get().get(accountId)?.takeUnless { it.isDemo }?.let { account ->
            try {
                withTimeoutOrNull(UNREGISTER_TIMEOUT_MS) { transport.get().unregister(account) }
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                PhotosLog.w(TAG, "Push unregistration failed", e)
            }
        }
        registrations.remove(accountId)
        notifications.cancelAll(accountId)
    }

    private companion object {
        const val TAG = "PushCleanup"
        const val UNREGISTER_TIMEOUT_MS = 15_000L
    }
}
