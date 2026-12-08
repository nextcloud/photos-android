/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasContentDescription
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The widgets' layouts with Glance's unit test API (SPEC §7.22). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en")
class WidgetLayoutTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val photo = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888)

    @Test
    fun aPhotoWithItsTitleAndDay() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(200.dp, 200.dp))
        provideComposable {
            WidgetLayout(
                WidgetContent.Photo(photo, "3 years ago", "Dec 7, 2023", "nc-photos://memory/years-3"),
                actionStartActivity(Intent()),
            )
        }
        onNode(hasText("3 years ago")).assertExists()
        onNode(hasText("Dec 7, 2023")).assertExists()
        onNode(hasContentDescription("3 years ago, Dec 7, 2023")).assertExists()
    }

    @Test
    fun aSmallWidgetLeavesTheDayOut() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(80.dp, 80.dp))
        provideComposable {
            WidgetLayout(WidgetContent.Photo(photo, "Lisbon", "Dec 7, 2023", "nc-photos://photo/1"), null)
        }
        onNode(hasText("Lisbon")).assertExists()
        onNode(hasText("Dec 7, 2023")).assertDoesNotExist()
    }

    @Test
    fun appLockShowsALockAndNoPhoto() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(200.dp, 200.dp))
        provideComposable { WidgetLayout(WidgetContent.Message(WidgetContent.Reason.LOCKED, "Favourites"), null) }
        onNode(hasText("Favourites")).assertExists()
        onNode(hasText("Locked")).assertExists()
    }

    @Test
    fun theBackupStatus() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(250.dp, 80.dp))
        provideComposable { WidgetLayout(WidgetContent.Backup("Up to date", active = false), null) }
        onNode(hasText("Backup")).assertExists()
        onNode(hasText("Up to date")).assertExists()
    }
}
