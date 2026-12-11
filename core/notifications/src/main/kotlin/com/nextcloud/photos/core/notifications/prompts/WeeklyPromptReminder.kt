/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications.prompts

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.extras.PromptThemes
import com.nextcloud.photos.core.data.extras.WeeklyPromptReminders
import com.nextcloud.photos.core.data.extras.WeeklyPromptRepository
import com.nextcloud.photos.core.data.extras.firstDayOfWeek
import com.nextcloud.photos.core.domain.extras.WeeklyPrompts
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
 * The weekly prompt's reminder (SPEC §8, as iOS §16.7.3): off by default; on the week's sixth day at 10:00 (Saturday
 * where weeks start on Monday), not for a week the user already added photos to. One WorkManager job waits for the
 * next one and plans the one after; it is planned again when the setting changes and after photos were added.
 */
@Singleton
class WeeklyPromptReminderScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val prompts: WeeklyPromptRepository,
    private val clock: Clock,
) : WeeklyPromptReminders {
    override suspend fun reschedule() = plan(ExistingWorkPolicy.REPLACE)

    /** From the job itself: the next one waits until this one has finished. */
    internal suspend fun scheduleNext() = plan(ExistingWorkPolicy.APPEND_OR_REPLACE)

    private suspend fun plan(policy: ExistingWorkPolicy) {
        val workManager = WorkManager.getInstance(context)
        val config = prompts.config.first()
        val account = accounts.currentAccount.first()
        if (!config.enabled || !config.reminders || account == null) {
            workManager.cancelUniqueWork(WORK)
            return
        }
        val zone = ZoneId.systemDefault()
        val now = clock.instant().atZone(zone)
        val current = WeeklyPrompts.prompt(now.toLocalDate(), firstDayOfWeek())
        val done = prompts.currentWeekDone(
            account.id,
            current,
            PromptThemes.albumName(context.resources, current),
        )
        val (_, time) = WeeklyPrompts.nextReminder(now.toLocalDateTime(), firstDayOfWeek(), done)
        val delay = Duration.between(now, time.atZone(zone)).toMillis().coerceAtLeast(0)
        val request = OneTimeWorkRequestBuilder<WeeklyPromptReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniqueWork(WORK, policy, request)
    }

    private companion object {
        const val WORK = "weekly-prompt-reminder"
    }
}

/** Shows the week's reminder unless photos were added to it meanwhile, then plans next week's. */
@HiltWorker
class WeeklyPromptReminderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val accounts: AccountRepository,
    private val prompts: WeeklyPromptRepository,
    private val notifications: AppNotifications,
    private val scheduler: WeeklyPromptReminderScheduler,
    private val clock: Clock,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val config = prompts.config.first()
        val account = accounts.currentAccount.first()
        if (config.enabled && config.reminders && account != null) {
            val day = clock.instant().atZone(ZoneId.systemDefault()).toLocalDate()
            val prompt = WeeklyPrompts.prompt(day, firstDayOfWeek())
            val resources = applicationContext.resources
            if (!prompts.currentWeekDone(account.id, prompt, PromptThemes.albumName(resources, prompt))) {
                val theme = PromptThemes.title(resources, prompt.theme)
                val hint = PromptThemes.hint(resources, prompt.theme)
                notifications.showWeeklyPrompt(
                    account,
                    resources.getString(R.string.weekly_prompt_title),
                    resources.getString(R.string.weekly_prompt_text, theme, hint),
                )
            }
        }
        scheduler.scheduleNext()
        return Result.success()
    }
}
