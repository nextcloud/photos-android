/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications.onthisday

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** The app's own On this day notification: its texts and settings (ME-1, SPEC §7.21). */
@RunWith(AndroidJUnit4::class)
class OnThisDayReminderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    private fun memory(years: Int, photos: Int) = Memory(
        id = "years-$years",
        kind = MemoryKind.YearsAgo(years),
        firstDay = LocalDate.of(2026 - years, 12, 12),
        lastDay = LocalDate.of(2026 - years, 12, 12),
        cover = 1,
        items = (1L..photos).toList(),
    )

    @Test
    fun oneYearNamesItSeveralCountThem() {
        val one = OnThisDayReminderTexts.text(resources, listOf(memory(3, 14)), locked = false)
        assertEquals("On this day", one.title)
        assertEquals("3 years ago today · 14 photos", one.body)
        val several = OnThisDayReminderTexts.text(resources, listOf(memory(1, 1), memory(5, 2)), locked = false)
        assertEquals("This day in 2 earlier years · 3 photos", several.body)
    }

    @Test
    fun lockedSaysNothingAboutThePhotos() {
        val locked = OnThisDayReminderTexts.text(resources, listOf(memory(3, 14)), locked = true)
        assertFalse(locked.body.contains("3"))
        assertEquals("Memories from this day are waiting for you.", locked.body)
    }

    @Test
    fun offByDefaultAndRemembersTheDay() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            File(folder.root, "on_this_day.preferences_pb")
        }
        val settings = OnThisDayReminderSettings(store)
        assertFalse(settings.enabled.first())
        assertNull(settings.lastShown())
        settings.setEnabled(true)
        settings.recordShown(LocalDate.of(2026, 12, 12))
        assertTrue(settings.enabled.first())
        assertEquals(LocalDate.of(2026, 12, 12), settings.lastShown())
    }
}
