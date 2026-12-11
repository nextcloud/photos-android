/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications.birthdays

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.people.BirthdayReminders
import com.nextcloud.photos.core.data.people.ContactBirthdays
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.domain.memories.Birthdays
import com.nextcloud.photos.core.notifications.AppNotifications
import com.nextcloud.photos.core.notifications.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The birthday reminders (SPEC §7.9, as iOS §22.3 `ContactBirthdays.scheduleReminders`): at 9:00 on the next birthday
 * of a matched person of the account shown, one WorkManager job waits for it and plans the next one. Nothing waits
 * while "Birthdays from Contacts" is off or nobody has a birthday; notifications are only shown where they are allowed
 * already (the app does not ask for them for this).
 */
@Singleton
class BirthdayReminderScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val birthdays: ContactBirthdays,
    private val clock: Clock,
) : BirthdayReminders {
    override suspend fun reschedule() = plan(ExistingWorkPolicy.REPLACE)

    /** From the job itself: the next one waits until this one has finished. */
    internal suspend fun scheduleNext() = plan(ExistingWorkPolicy.APPEND_OR_REPLACE)

    private suspend fun plan(policy: ExistingWorkPolicy) {
        val workManager = WorkManager.getInstance(context)
        val account = accounts.currentAccount.first()
        val people = account?.let { birthdays.personBirthdays(it.id).first() }.orEmpty()
        val zone = ZoneId.systemDefault()
        val now = clock.instant().atZone(zone)
        val next = Birthdays.nextReminder(people, now.toLocalDateTime())
        if (next == null) {
            workManager.cancelUniqueWork(WORK)
            return
        }
        val delay = Duration.between(now, next.atZone(zone)).toMillis().coerceAtLeast(0)
        val request = OneTimeWorkRequestBuilder<BirthdayReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniqueWork(WORK, policy, request)
    }

    private companion object {
        const val WORK = "birthday-reminder"
    }
}

/**
 * Shows today's birthdays ("Anna's birthday" / "It's Anna's birthday today. Look back at their birthdays and send a
 * photo?"; with app lock on only "A birthday today"); a tap opens the person. Then plans the next one.
 */
@HiltWorker
class BirthdayReminderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val accounts: AccountRepository,
    private val birthdays: ContactBirthdays,
    private val settings: SettingsRepository,
    private val notifications: AppNotifications,
    private val scheduler: BirthdayReminderScheduler,
    private val clock: Clock,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val account = accounts.currentAccount.first()
        if (account != null) {
            val today = clock.instant().atZone(ZoneId.systemDefault()).toLocalDate()
            val locked = settings.settings.first().appLock
            val resources = applicationContext.resources
            birthdays.personBirthdays(account.id).first()
                .filter { Birthdays.isToday(it.contact, today) }
                .forEach { birthday ->
                    val title = if (locked) {
                        resources.getString(R.string.birthday_reminder_locked)
                    } else {
                        resources.getString(R.string.birthday_reminder_title, birthday.person)
                    }
                    val text = if (locked) "" else resources.getString(R.string.birthday_reminder_text, birthday.person)
                    notifications.showBirthday(account, birthday.contact.uid, birthday.person, title, text)
                }
        }
        scheduler.scheduleNext()
        return Result.success()
    }
}
