/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.push

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.PushAvailability
import com.nextcloud.photos.core.model.PushTransportKind
import com.nextcloud.photos.core.notifications.PushTransport
import com.nextcloud.photos.core.notifications.WebPushRegistrar
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.unifiedpush.android.connector.UnifiedPush
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Push without Google services (F-Droid build, also qa and dev; SPEC §7.21): a UnifiedPush distributor app (ntfy,
 * NextPush, Sunup, …) gives every account a Web Push endpoint, registered with the notifications app's web push
 * ([WebPushRegistrar], Nextcloud 34+ with web push on). Without a distributor there is no push; Settings ›
 * Notifications says so.
 */
@Singleton
class UnifiedPushTransport @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val registrar: WebPushRegistrar,
    private val accounts: AccountRepository,
) : PushTransport {

    override val kind = PushTransportKind.UNIFIED_PUSH

    private val state = MutableStateFlow(current())

    override val availability: StateFlow<PushAvailability> = state.asStateFlow()

    override val canChooseProvider: Boolean
        get() = UnifiedPush.getDistributors(context).isNotEmpty()

    private fun current(): PushAvailability {
        val distributor = UnifiedPush.getAckDistributor(context) ?: UnifiedPush.getSavedDistributor(context)
        return when {
            distributor != null -> PushAvailability.Ready(appName(distributor))
            else -> PushAvailability.NoDistributor(installed = UnifiedPush.getDistributors(context).isNotEmpty())
        }
    }

    private fun refresh() {
        state.value = current()
    }

    override suspend fun sync(accounts: List<Account>) {
        if (state.value !is PushAvailability.Ready) return
        accounts.forEach { account ->
            val vapid = registrar.vapidKey(account) ?: return@forEach
            // One registration ("instance") per account; the distributor answers in PhotosPushService.
            UnifiedPush.register(context, account.id.value, account.label, vapid)
        }
    }

    override suspend fun unregister(account: Account) {
        registrar.unregister(account)
        UnifiedPush.unregister(context, account.id.value)
        refresh()
    }

    /** After the notification question: the default distributor is taken when there is one (it may ask which). */
    override fun onActivity(activity: Activity) {
        refresh()
        if (state.value is PushAvailability.Ready || UnifiedPush.getDistributors(context).isEmpty()) return
        UnifiedPush.tryUseCurrentOrDefaultDistributor(activity) { refresh() }
    }

    override fun chooseProvider(activity: Activity, onChosen: () -> Unit) {
        UnifiedPush.tryPickDistributor(activity) { picked ->
            if (!picked) {
                UnifiedPush.getDistributors(context).singleOrNull()?.let { UnifiedPush.saveDistributor(context, it) }
            }
            refresh()
            onChosen()
        }
    }

    /** The distributor stopped knowing an account, or was uninstalled. */
    fun onUnregistered() = refresh()

    private fun appName(packageName: String): String = try {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        context.packageManager.getApplicationLabel(info).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        PhotosLog.w(TAG, "Distributor not installed", e)
        packageName
    }

    private companion object {
        const val TAG = "UnifiedPush"
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class UnifiedPushModule {
    @Binds
    abstract fun transport(impl: UnifiedPushTransport): PushTransport
}
