/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** The media permission states of the backup setup (SPEC §7.18.1) on each Android version. */
@RunWith(AndroidJUnit4::class)
class MediaPermissionsTest {
    private val images = MediaPermissions.READ_MEDIA_IMAGES
    private val video = MediaPermissions.READ_MEDIA_VIDEO
    private val selected = MediaPermissions.READ_MEDIA_VISUAL_USER_SELECTED
    private val legacy = Manifest.permission.READ_EXTERNAL_STORAGE
    private val location = Manifest.permission.ACCESS_MEDIA_LOCATION

    private fun state(sdk: Int, vararg granted: String) = MediaPermissions.state(sdk) { it in granted }

    @Test
    fun requestedPerAndroidVersion() {
        assertEquals(listOf(legacy), MediaPermissions.requested(SDK_9))
        assertEquals(listOf(legacy, location), MediaPermissions.requested(SDK_12))
        assertEquals(listOf(images, video, location), MediaPermissions.requested(SDK_13))
        assertEquals(listOf(images, video, selected, location), MediaPermissions.requested(SDK_14))
        assertEquals(listOf(images, video, selected, location), MediaPermissions.requested(SDK_16))
    }

    @Test
    fun android14AllowAll() {
        assertEquals(MediaPermissionState(MediaAccess.FULL, true), state(SDK_14, images, video, selected, location))
    }

    /** "Select photos": only READ_MEDIA_VISUAL_USER_SELECTED is granted (ACCESS_MEDIA_LOCATION comes along). */
    @Test
    fun android14SelectPhotosIsPartial() {
        assertEquals(MediaPermissionState(MediaAccess.PARTIAL, true), state(SDK_14, selected, location))
    }

    @Test
    fun android14DontAllow() {
        val denied = state(SDK_14)
        assertEquals(MediaAccess.NONE, denied.access)
        assertFalse(denied.canBackUp)
        assertFalse("No location without media", state(SDK_14, location).location)
    }

    @Test
    fun android13HasNoPartialAccessButImagesOnlyIsPartial() {
        assertEquals(MediaAccess.FULL, state(SDK_13, images, video).access)
        assertEquals(MediaAccess.PARTIAL, state(SDK_13, images).access)
        assertEquals("Only Android 14 knows user-selected access", MediaAccess.NONE, state(SDK_13, selected).access)
    }

    @Test
    fun android12AndOlderUseReadExternalStorage() {
        assertEquals(MediaPermissionState(MediaAccess.FULL, true), state(SDK_12, legacy, location))
        assertEquals(MediaPermissionState(MediaAccess.FULL, false), state(SDK_12, legacy))
        assertEquals(MediaAccess.NONE, state(SDK_12, images, video).access)
    }

    @Test
    fun android9HasNoMediaLocationPermission() {
        assertEquals(MediaPermissionState(MediaAccess.FULL, true), state(SDK_9, legacy))
    }

    /** The app's real permission state, as Robolectric's package manager grants it (Android 16). */
    @Test
    fun grantedPermissionsOfTheApp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertEquals(MediaAccess.NONE, MediaPermissions.state(app).access)

        shadowOf(app).grantPermissions(selected, location)
        assertEquals(MediaPermissionState(MediaAccess.PARTIAL, true), MediaPermissions.state(app))

        shadowOf(app).grantPermissions(images, video)
        val full = MediaPermissions.state(app)
        assertEquals(MediaAccess.FULL, full.access)
        assertTrue(full.canBackUp)

        shadowOf(app).denyPermissions(images, video, selected, location)
        assertEquals(MediaPermissionState(MediaAccess.NONE, false), MediaPermissions.state(app))
    }

    private companion object {
        const val SDK_9 = 28
        const val SDK_12 = 32
        const val SDK_13 = 33
        const val SDK_14 = 34
        const val SDK_16 = 36
    }
}
