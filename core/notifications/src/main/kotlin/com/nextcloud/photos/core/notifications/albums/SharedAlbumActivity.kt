/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications.albums

import android.app.ActivityManager
import android.content.Context
import android.content.res.Resources
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AlbumActivity
import com.nextcloud.photos.core.model.isDemo
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.notifications.AppNotifications
import com.nextcloud.photos.core.notifications.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private val Context.sharedAlbumStore: DataStore<Preferences> by preferencesDataStore(name = "shared_album_activity")

/** "Shared albums" in Settings › Notifications (SH-9, as iOS): on by default; shown only where allowed already. */
@Singleton
class SharedAlbumNotificationSettings internal constructor(private val store: DataStore<Preferences>) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context.sharedAlbumStore)

    val enabled: Flow<Boolean> = store.data.map { it[ENABLED] ?: true }

    suspend fun setEnabled(enabled: Boolean) {
        store.edit { it[ENABLED] = enabled }
    }

    internal companion object {
        val ENABLED = booleanPreferencesKey("enabled")
    }
}

/** What the notification says (as iOS `SharedAlbumNotifications`): one album by name, else how many. */
object SharedAlbumTexts {
    data class Text(val title: String, val body: String)

    fun text(resources: Resources, news: List<AlbumActivity>, locked: Boolean): Text {
        val title = resources.getString(R.string.shared_album_activity_title)
        val one = news.singleOrNull()
        val body = when {
            locked || one == null ->
                resources.getQuantityString(R.plurals.shared_album_activity_albums, news.size, news.size)

            one.newAlbum && one.owner != null ->
                resources.getString(R.string.shared_album_activity_shared_by, one.owner, one.title)

            one.newAlbum -> resources.getString(R.string.shared_album_activity_shared, one.title)

            else -> resources.getQuantityString(R.plurals.shared_album_activity_added, one.added, one.added, one.title)
        }
        return Text(title, body)
    }
}

/**
 * Looks for activity in shared albums in the background (SH-9, as iOS: a background refresh compares the album
 * listings) and announces what is new with a local notification while the app is not in front; a tap opens the album,
 * or the app when there are several. The server tells nobody who added photos (companion S5), so it says how many.
 */
class SharedAlbumActivityChecker @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val features: ServerFeaturesRepository,
    private val albums: AlbumRepository,
    private val settings: SettingsRepository,
    private val notifications: SharedAlbumNotificationSettings,
    private val appNotifications: AppNotifications,
) {
    suspend fun check() {
        accounts.accounts.first().filterNot { it.isDemo }.forEach { account ->
            if (features.observe(account.id).first()?.photosDav != true) return@forEach
            try {
                check(account)
            } catch (e: NetworkException) {
                PhotosLog.d(TAG, "Shared albums not checked", e)
            }
        }
    }

    private suspend fun check(account: Account) {
        val before = albums.activity(account.id).first().associate { it.id to it.added }
        albums.refresh(account, force = true)
        val after = albums.activity(account.id).first()
        val news = after.filter { (before[it.id] ?: 0) < it.added || it.id !in before }
        if (news.isEmpty() || !wanted()) return
        val locked = settings.settings.first().appLock
        val text = SharedAlbumTexts.text(context.resources, after, locked)
        appNotifications.showSharedAlbums(account, after.singleOrNull(), text.title, text.body)
    }

    /** On, allowed, and the app is not in front (where the row in Collections shows it). */
    private suspend fun wanted(): Boolean = notifications.enabled.first() && appNotifications.allowed() && !inFront()

    private fun inFront(): Boolean {
        val state = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(state)
        return state.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    private companion object {
        const val TAG = "SharedAlbumActivity"
    }
}

/** Every 15 minutes with a network (as iOS's background refresh). */
@Singleton
class SharedAlbumActivityScheduler @Inject constructor(@param:ApplicationContext private val context: Context) {
    fun ensureScheduled() {
        val request = PeriodicWorkRequestBuilder<SharedAlbumActivityWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private companion object {
        const val WORK = "shared-album-activity"
        const val INTERVAL_MINUTES = 15L
    }
}

@HiltWorker
class SharedAlbumActivityWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val checker: SharedAlbumActivityChecker,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        checker.check()
        return Result.success()
    }
}
