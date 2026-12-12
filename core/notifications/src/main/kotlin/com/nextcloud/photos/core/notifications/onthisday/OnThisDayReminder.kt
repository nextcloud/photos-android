/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications.onthisday

import android.content.Context
import android.content.res.Resources
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.domain.extras.PhotoOfTheDay
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.notifications.AppNotifications
import com.nextcloud.photos.core.notifications.R
import com.nextcloud.photos.core.notifications.daily.NotificationImages
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private val Context.onThisDayReminderStore: DataStore<Preferences> by preferencesDataStore(name = "on_this_day_local")

/**
 * The app's own On this day notification (ME-1, SPEC §7.21) for servers that do not send the Photos app's daily
 * notification (`onThisDayNotifications` missing, iOS's server feature 28): on this device, off by default as the
 * photo of the day, and which day it was last shown on (one a day).
 */
@Singleton
class OnThisDayReminderSettings internal constructor(private val store: DataStore<Preferences>) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context.onThisDayReminderStore)

    val enabled: Flow<Boolean> = store.data.map { it[ENABLED] ?: false }

    suspend fun setEnabled(enabled: Boolean) {
        store.edit { it[ENABLED] = enabled }
    }

    /** The day it was last shown on. */
    suspend fun lastShown(): LocalDate? =
        store.data.first()[LAST]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    suspend fun recordShown(day: LocalDate) {
        store.edit { it[LAST] = day.toString() }
    }

    internal companion object {
        val ENABLED = booleanPreferencesKey("enabled")
        val LAST = stringPreferencesKey("last")
    }
}

/** What the notification says: the years of today's On this day memories, never the photos with app lock on. */
object OnThisDayReminderTexts {
    data class Text(val title: String, val body: String)

    fun text(resources: Resources, memories: List<Memory>, locked: Boolean): Text {
        val title = resources.getString(R.string.on_this_day_reminder_title)
        if (locked) return Text(title, resources.getString(R.string.on_this_day_reminder_locked))
        val years = memories.mapNotNull { (it.kind as? MemoryKind.YearsAgo)?.years }.distinct().sorted()
        val count = memories.sumOf { it.items.size }
        val body = years.singleOrNull()?.let {
            resources.getQuantityString(R.plurals.on_this_day_reminder_years_ago, it, it)
        } ?: resources.getQuantityString(R.plurals.on_this_day_reminder_earlier_years, years.size, years.size)
        return Text(title, resources.getString(R.string.on_this_day_reminder_body, body, photos(resources, count)))
    }

    private fun photos(resources: Resources, count: Int) =
        resources.getQuantityString(R.plurals.on_this_day_reminder_photos, count, count)
}

/**
 * Posts the On this day notification of the account shown when its server does not send one: today's ME-1 memories
 * as the Memories tab shows them, the newest year's cover as the picture (none with app lock on). A tap opens On this
 * day. Nothing on a day without memories; never twice on one day.
 */
class OnThisDayReminderNotifier @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val features: ServerFeaturesRepository,
    private val memories: MemoriesRepository,
    private val settings: SettingsRepository,
    private val reminder: OnThisDayReminderSettings,
    private val images: NotificationImages,
    private val notifications: AppNotifications,
    private val clock: Clock,
) {
    /** Shows today's memories; false when nothing was shown. */
    suspend fun post(): Boolean {
        val zone = ZoneId.systemDefault()
        val today = clock.instant().atZone(zone).toLocalDate()
        val account = accountToNotify(today) ?: return false
        val onThisDay = memories.memories(account.id, zone).first().onThisDay
        if (onThisDay.isEmpty()) return false
        val locked = settings.settings.first().appLock
        val text = OnThisDayReminderTexts.text(context.resources, onThisDay, locked)
        val cover = onThisDay.minByOrNull { (it.kind as? MemoryKind.YearsAgo)?.years ?: Int.MAX_VALUE }
        val picture = if (locked || cover == null || cover.coverEtag.isEmpty()) {
            null
        } else {
            images.bitmap(account, cover.cover, cover.coverEtag)
        }
        reminder.recordShown(today)
        notifications.showOnThisDay(account, text.title, text.body, picture)
        return true
    }

    /**
     * The account shown, when the notification is on and allowed, its server sends none (it is switched in Settings ›
     * Notifications then) and it was not shown [today] yet.
     */
    private suspend fun accountToNotify(today: LocalDate): Account? {
        val account = accounts.currentAccount.first()
        val wanted = reminder.enabled.first() && notifications.allowed() && reminder.lastShown() != today
        return account?.takeIf {
            wanted && features.observe(it.id).first()?.photos?.onThisDayNotifications == null
        }
    }
}

/**
 * Plans the next On this day notification at 9:00 (the photo of the day's default time): one WorkManager job, which
 * posts and plans the next one. Nothing is planned while the setting is off.
 */
@Singleton
class OnThisDayReminderScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val reminder: OnThisDayReminderSettings,
    private val clock: Clock,
) {
    /** The setting (Settings › Notifications › On this day where the server sends none). */
    val enabled: Flow<Boolean> get() = reminder.enabled

    /** Turns it on or off and plans the next one (or cancels it). */
    suspend fun setEnabled(enabled: Boolean) {
        reminder.setEnabled(enabled)
        plan(ExistingWorkPolicy.REPLACE)
    }

    /** App start: keeps a job that waits already. */
    suspend fun ensureScheduled() = plan(ExistingWorkPolicy.KEEP)

    /** From the job itself: the next one waits until this one has finished. */
    internal suspend fun scheduleNext() = plan(ExistingWorkPolicy.APPEND_OR_REPLACE)

    private suspend fun plan(policy: ExistingWorkPolicy) {
        val workManager = WorkManager.getInstance(context)
        if (!reminder.enabled.first()) {
            workManager.cancelUniqueWork(WORK)
            return
        }
        val now = clock.instant().atZone(ZoneId.systemDefault())
        val fire = PhotoOfTheDay.nextFire(now.toLocalDateTime(), PhotoOfTheDay.DEFAULT_TIME).atZone(now.zone)
        val request = OneTimeWorkRequestBuilder<OnThisDayReminderWorker>()
            .setInitialDelay(Duration.between(now, fire).toMillis(), TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniqueWork(WORK, policy, request)
    }

    private companion object {
        const val WORK = "on-this-day-local"
    }
}

/** Posts today's On this day notification, then plans tomorrow's. */
@HiltWorker
class OnThisDayReminderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val notifier: OnThisDayReminderNotifier,
    private val scheduler: OnThisDayReminderScheduler,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try {
            notifier.post()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            PhotosLog.w(TAG, "No On this day notification", e)
        }
        scheduler.scheduleNext()
        return Result.success()
    }

    private companion object {
        const val TAG = "OnThisDayLocal"
    }
}
