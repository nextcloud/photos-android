/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications.daily

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.extras.DailyPhotoChoice
import com.nextcloud.photos.core.domain.extras.PhotoOfTheDay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.util.Locale

/** The photo of the day's texts and settings (SPEC §8, as photos-apple `PhotoOfTheDayNotificationTests`). */
@RunWith(AndroidJUnit4::class)
class PhotoOfTheDayNotificationTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun lockedNotificationsSayNothingAboutThePhoto() {
        val choice = DailyPhotoChoice(1, DailyPhotoChoice.Reason.YearsAgo(3), LocalDate.of(2023, 11, 24), "Lisbon")
        val open = PhotoOfTheDayTexts.text(resources, choice, locked = false, Locale.US)
        assertEquals("On this day 3 years ago · Lisbon", open.body)
        val locked = PhotoOfTheDayTexts.text(resources, choice, locked = true, Locale.US)
        assertFalse(locked.body.contains("Lisbon"))
        assertFalse(locked.body.contains("3"))
        assertEquals(open.title, locked.title)
    }

    @Test
    fun aroundThisDayAndFavourites() {
        val week = DailyPhotoChoice(1, DailyPhotoChoice.Reason.AroundThisDay(1), LocalDate.of(2025, 11, 22), null)
        assertEquals("This week 1 year ago", PhotoOfTheDayTexts.text(resources, week, false, Locale.US).body)
        val favorite = DailyPhotoChoice(1, DailyPhotoChoice.Reason.Favorite, LocalDate.of(2019, 6, 3), "")
        assertEquals(
            "From your favorites · June 2019",
            PhotoOfTheDayTexts.text(resources, favorite, false, Locale.US).body,
        )
    }

    @Test
    fun settingsDefaultToOffAtNineAndKeepTheHistory() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            File(folder.root, "daily.preferences_pb")
        }
        val settings = PhotoOfTheDaySettings(store)
        val config = settings.config.first()
        assertFalse(config.enabled)
        assertEquals(PhotoOfTheDay.DEFAULT_TIME, config.minutes)

        settings.setEnabled(true)
        settings.setTime(25 * 60)
        assertTrue(settings.config.first().enabled)
        assertEquals(24 * 60 - 1, settings.config.first().minutes)

        settings.record(LocalDate.of(2026, 8, 1), 4)
        settings.record(LocalDate.of(2026, 11, 20), 1)
        settings.record(LocalDate.of(2026, 11, 24), 2)
        // August is more than 60 days before the last day noted.
        assertEquals(
            mapOf(LocalDate.of(2026, 11, 20) to 1L, LocalDate.of(2026, 11, 24) to 2L),
            settings.history(),
        )
    }
}
