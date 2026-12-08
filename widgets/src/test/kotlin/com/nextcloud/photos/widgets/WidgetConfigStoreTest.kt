/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.WidgetConfig
import com.nextcloud.photos.core.model.WidgetInterval
import com.nextcloud.photos.core.model.WidgetSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** The widgets' settings (SPEC §7.22): kept per widget, forgotten with the widget or the account (§4.3). */
@RunWith(AndroidJUnit4::class)
class WidgetConfigStoreTest {
    private val store = DataStoreWidgetConfigStore(ApplicationProvider.getApplicationContext())

    @Test
    fun keepsWhatWasChosenAndForgetsRemovedWidgets() = runTest {
        val frame = WidgetConfig("a", WidgetSource.Album(3, "Trip"), WidgetInterval.FIFTEEN_MINUTES, shuffle = false)
        store.set(1, frame)
        store.set(2, WidgetConfig())
        assertEquals(frame, store.get(1))
        store.retain(setOf(2))
        assertNull(store.get(1))
        assertEquals(WidgetConfig(), store.get(2))
    }

    @Test
    fun aRemovedAccountsWidgetsFollowTheAccountShown() = runTest {
        store.set(5, WidgetConfig("a", WidgetSource.Album(3, "Trip")))
        store.set(6, WidgetConfig("b", WidgetSource.Memories))
        store.forgetAccount("a")
        assertEquals(WidgetConfig(account = null, source = WidgetSource.Favorites), store.get(5))
        assertEquals(WidgetConfig("b", WidgetSource.Memories), store.get(6))
    }
}
