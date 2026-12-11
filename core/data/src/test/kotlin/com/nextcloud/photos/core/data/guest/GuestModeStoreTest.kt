/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.guest

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.AccountId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

/** Guest Mode is kept until it is ended or its account goes (SPEC §8, as iOS `GuestMode`). */
@RunWith(AndroidJUnit4::class)
class GuestModeStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val show = GuestShow("alice@cloud", GuestShow.Kind.ALBUM, "Summer", items = listOf(3, 1, 2), startedAt = 5)

    @Test
    fun keptUntilEndedAndEmptyShowsDoNotStart() = runTest {
        val file = File(folder.root, "guest.preferences_pb")
        val store = GuestModeStore(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })
        store.start(show.copy(items = emptyList()))
        assertNull(store.current())
        store.start(show)
        assertEquals(show, store.current())
        store.cleanUp(AccountId("bob@cloud"))
        assertEquals(show, store.current())
        store.cleanUp(AccountId("alice@cloud"))
        assertNull(store.current())
        store.start(show)
        store.end()
        assertNull(store.current())
    }
}
