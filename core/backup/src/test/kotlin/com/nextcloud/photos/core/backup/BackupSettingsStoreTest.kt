/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.DateSubfolders
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupSettingsStoreTest {
    private val store = DataStoreBackupSettingsStore(ApplicationProvider.getApplicationContext())
    private val alice = AccountId("alice")
    private val bob = AccountId("bob")

    @Test
    fun choicesArePerAccountAndRemovedWithTheAccount() = runTest {
        assertEquals(BackupSettings(), store.current(alice))
        val camera = BackupFolder(
            relativePath = "DCIM/Camera/",
            name = "Camera",
            enabled = true,
            dateSubfolders = DateSubfolders.YEAR_MONTH,
            sameAsFilesApp = true,
        )
        store.update(alice) { it.copy(wanted = true, setUp = true).withFolder(camera) }

        val stored = store.current(alice)
        assertTrue(stored.wanted)
        assertEquals(listOf(camera), stored.folders)
        assertEquals(BackupSettings(), store.current(bob))

        BackupSettingsCleanup(store).cleanUp(alice)
        assertEquals(BackupSettings(), store.current(alice))

        // The step after the first login is offered once per device. (One test: the DataStore is a process singleton.)
        assertFalse(store.offerShown.first())
        store.setOfferShown()
        assertTrue(store.offerShown.first())
    }
}
