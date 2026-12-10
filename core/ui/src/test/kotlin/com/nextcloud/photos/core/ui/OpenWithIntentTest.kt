/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** "Open with" (SPEC §7.24): the original goes to another app with read access, never to this app's own viewer. */
@RunWith(AndroidJUnit4::class)
class OpenWithIntentTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val request = OpenRequest(Uri.parse("content://${context.packageName}.originals/a/42"), "image/jpeg")
    private val gallery = ComponentName("org.example.gallery", "org.example.gallery.View")
    private val own = ComponentName(context.packageName, "com.nextcloud.photos.OpenWithActivity")

    private fun installViewer(component: ComponentName) {
        val packages = shadowOf(context.packageManager)
        packages.addActivityIfNotPresent(component)
        packages.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataType("image/*")
            },
        )
    }

    @Test
    fun theOriginalIsViewedByAnotherAppWithReadAccess() {
        installViewer(gallery)
        installViewer(own)

        val chooser = openWithIntent(context, request, "Open with")!!

        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val view = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_VIEW, view.action)
        assertEquals(request.uri, view.data)
        assertEquals("image/jpeg", view.type)
        assertTrue(view.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(request.uri, view.clipData!!.getItemAt(0).uri)
        @Suppress("DEPRECATION")
        val excluded = chooser.getParcelableArrayExtra(Intent.EXTRA_EXCLUDE_COMPONENTS)!!
        assertArrayEquals(arrayOf(own), excluded)
        assertNotEquals(gallery, excluded.single())
    }

    @Test
    fun withoutAnotherAppThereIsNothingToOpen() {
        installViewer(own)
        assertNull(openWithIntent(context, request, "Open with"))
    }

    /** "Use as" (VW-7A): the original goes to the system's wallpaper picker or contacts with read access. */
    @Test
    fun useAsAttachesTheOriginal() {
        val wallpaper = ComponentName("com.android.wallpaper", "com.android.wallpaper.SetWallpaper")
        val packages = shadowOf(context.packageManager)
        packages.addActivityIfNotPresent(wallpaper)
        packages.addIntentFilterForActivity(
            wallpaper,
            IntentFilter(Intent.ACTION_ATTACH_DATA).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataType("image/*")
            },
        )

        val chooser = useAsIntent(context, request, "Use as")!!

        val attach = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_ATTACH_DATA, attach.action)
        assertEquals(request.uri, attach.data)
        assertEquals("image/jpeg", attach.getStringExtra("mimeType"))
        assertTrue(attach.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test
    fun withoutAnAppToTakeItThereIsNoUseAs() {
        assertNull(useAsIntent(context, request, "Use as"))
    }
}
