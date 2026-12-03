/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.managed

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.ManagedConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManagedConfigurationTest {
    @Test
    fun readsRestrictions() {
        val bundle = Bundle().apply {
            putString("serverUrl", " https://Cloud.example.com/ ")
            putBoolean("disableScreenshots", true)
        }
        val config = RestrictionsManagedConfigurationRepository.fromBundle(bundle)
        assertEquals("https://Cloud.example.com", config.serverUrl)
        assertTrue(config.disableScreenshots)
        assertFalse(config.disableBackup)
    }

    @Test
    fun emptyBundleMeansNoRestrictions() {
        assertEquals(ManagedConfiguration(), RestrictionsManagedConfigurationRepository.fromBundle(Bundle()))
    }

    @Test
    fun onlyManagedServerIsAllowed() {
        val config = ManagedConfiguration(serverUrl = "https://cloud.example.com")
        assertTrue(config.allowsServer("https://CLOUD.example.com/"))
        assertFalse(config.allowsServer("https://evil.example.com"))
        assertTrue(ManagedConfiguration().allowsServer("https://any.example.com"))
    }
}
