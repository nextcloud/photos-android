/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.push

import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.nextcloud.photos.BuildConfig
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.PushAvailability
import com.nextcloud.photos.core.model.PushTransportKind
import com.nextcloud.photos.core.model.isDemo
import com.nextcloud.photos.core.notifications.ProxyPushRegistrar
import com.nextcloud.photos.core.notifications.PushProxyConfig
import com.nextcloud.photos.core.notifications.PushTransport
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Push in the Google Play build (SPEC §7.21): Firebase Cloud Messaging through the Nextcloud push proxy, as the Files
 * app. The Firebase project comes from the build (`photos.firebase.*` Gradle properties, CI secrets; see
 * app/build.gradle.kts); without it push is off ("not set up in this build"). No google-services plugin, no
 * analytics: Firebase is started here with only what messaging needs.
 */
@Singleton
class FirebasePushTransport @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val registrar: ProxyPushRegistrar,
    private val proxy: PushProxyConfig,
    private val accounts: AccountRepository,
) : PushTransport {

    override val kind = PushTransportKind.FIREBASE

    private val state = MutableStateFlow(start())

    override val availability: StateFlow<PushAvailability> = state.asStateFlow()

    private fun start(): PushAvailability {
        val options = options() ?: return PushAvailability.NotConfigured
        if (proxy.proxyServer.isEmpty()) return PushAvailability.NotConfigured
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) != ConnectionResult.SUCCESS) {
            return PushAvailability.NoPlayServices
        }
        if (FirebaseApp.getApps(context).isEmpty()) FirebaseApp.initializeApp(context, options)
        return PushAvailability.Ready()
    }

    override suspend fun sync(accounts: List<Account>) {
        if (state.value !is PushAvailability.Ready) return
        val token = token() ?: return
        registrar.sync(token, accounts)
    }

    /** Firebase gave this installation a new token: every account registers it. */
    suspend fun onNewToken(token: String) {
        if (state.value !is PushAvailability.Ready) return
        registrar.sync(token, accounts.accounts.first().filterNot { it.isDemo })
    }

    override suspend fun unregister(account: Account) = registrar.unregister(account)

    private suspend fun token(): String? = suspendCancellableCoroutine { continuation ->
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (!task.isSuccessful) PhotosLog.w(TAG, "No Firebase token", task.exception)
            continuation.resume(if (task.isSuccessful) task.result else null)
        }
    }

    private companion object {
        const val TAG = "FirebasePush"

        fun options(): FirebaseOptions? {
            if (BuildConfig.FIREBASE_APP_ID.isEmpty() || BuildConfig.FIREBASE_SENDER_ID.isEmpty()) return null
            return FirebaseOptions.Builder()
                .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID)
                .build()
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class FirebasePushModule {
    @Binds
    abstract fun transport(impl: FirebasePushTransport): PushTransport
}
