/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications.di

import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.extras.WeeklyPromptReminders
import com.nextcloud.photos.core.data.people.BirthdayReminders
import com.nextcloud.photos.core.notifications.DataStorePushRegistrations
import com.nextcloud.photos.core.notifications.KeystorePushKeys
import com.nextcloud.photos.core.notifications.PushAccountCleanup
import com.nextcloud.photos.core.notifications.PushKeys
import com.nextcloud.photos.core.notifications.PushRegistrations
import com.nextcloud.photos.core.notifications.birthdays.BirthdayReminderScheduler
import com.nextcloud.photos.core.notifications.prompts.WeeklyPromptReminderScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** The app's flavors bind the push transport (Firebase in gplay, UnifiedPush in generic). */
@Module
@InstallIn(SingletonComponent::class)
abstract class NotificationsModule {
    @Binds
    abstract fun registrations(impl: DataStorePushRegistrations): PushRegistrations

    @Binds
    abstract fun keys(impl: KeystorePushKeys): PushKeys

    @Binds
    abstract fun weeklyPromptReminders(impl: WeeklyPromptReminderScheduler): WeeklyPromptReminders

    @Binds
    abstract fun birthdayReminders(impl: BirthdayReminderScheduler): BirthdayReminders

    @Binds
    @IntoSet
    abstract fun cleanup(impl: PushAccountCleanup): AccountCleanup
}
