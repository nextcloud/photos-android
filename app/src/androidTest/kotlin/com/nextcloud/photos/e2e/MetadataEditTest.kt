/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.MainActivity
import com.nextcloud.photos.feature.organize.FixedLocationPicker
import com.nextcloud.photos.feature.organize.LatLng
import com.nextcloud.photos.feature.organize.LocationPickerTesting
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.startsWith
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.TimeZone
import kotlin.math.abs

/**
 * Metadata editing (SPEC §7.16) end to end: a place and a new capture time set in the viewer reach the server. The
 * test server is Nextcloud 33, which has no metadata editing: the app writes them into the photo's EXIF and uploads
 * it as a new version, and the server reads them from it.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class MetadataEditTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val name = "Metadata-${System.nanoTime()}.jpg"

    @Before
    fun plainMap() {
        LocationPickerTesting.map = FixedLocationPicker(LatLng(PARIS_LATITUDE, PARIS_LONGITUDE))
    }

    @After
    fun cleanUp() {
        LocationPickerTesting.map = null
        TestServer.delete(name)
    }

    private fun signedIn(): ActivityScenario<MainActivity> {
        val scenario = ActivityScenario.launch<MainActivity>(
            Intent(Intent.ACTION_VIEW, TestServer.loginLink(TestServer.url))
                .setClass(ApplicationProvider.getApplicationContext(), MainActivity::class.java),
        )
        compose.waitUntilAtLeastOneExists(hasText("Log in?"), TIMEOUT)
        compose.onNode(hasText("Log in") and hasAnyAncestor(isDialog())).performClick()
        compose.skipBackupOffer()
        return scenario
    }

    private fun openMenuItem(label: String) {
        compose.waitUntilAtLeastOneExists(hasContentDescription("More"), TIMEOUT)
        compose.onNode(hasContentDescription("More")).performClick()
        compose.waitUntilAtLeastOneExists(hasText(label), TIMEOUT)
        compose.onNode(hasText(label)).performClick()
    }

    private fun applyAndClose() {
        compose.waitUntilAtLeastOneExists(hasText("Apply") and isEnabled(), TIMEOUT)
        compose.onNode(hasText("Apply")).performClick()
        compose.waitUntilAtLeastOneExists(hasText("changed", substring = true), TIMEOUT)
        // On failure, say what the sheet says (for example why the photo was not changed).
        val texts = compose.onAllNodes(hasText("", substring = true), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.joinToString() }
        assertTrue("Sheet shows: $texts", texts.any { it == "1 item changed" })
        compose.onNode(hasText("Done")).performClick()
    }

    @Test
    fun placeAndDateReachTheServer() {
        // In 2031, so that its tile is the only one of that year; no EXIF, so the date is the modification time.
        TestServer.upload(name, jpeg(), mtime = MTIME_2031)
        val tile = allOf(withContentDescription(startsWith("Photo, ")), withContentDescription(containsString("2031")))
        signedIn().use {
            waitForView(first(tile)).perform(click())

            openMenuItem("Set location…")
            compose.waitUntilAtLeastOneExists(hasText("Use this place"), TIMEOUT)
            // The test map's centre is Paris.
            compose.waitUntilAtLeastOneExists(hasText("Use this place") and isEnabled(), TIMEOUT)
            // The place search sits above the map: on small screens the button is below the fold.
            compose.onNode(hasText("Use this place")).performScrollTo().performClick()
            applyAndClose()
            eventually(SERVER_TIMEOUT) {
                val position = TestServer.photoMetadata(name).second
                position != null && abs(position.first - PARIS_LATITUDE) < TOLERANCE &&
                    abs(position.second - PARIS_LONGITUDE) < TOLERANCE
            }

            openMenuItem("Adjust date and time…")
            compose.waitUntilAtLeastOneExists(hasContentDescription("More Days"), TIMEOUT)
            compose.onNode(hasContentDescription("More Days")).performClick()
            applyAndClose()
            // Nextcloud 33 reads the written wall-clock time (this device's zone) as UTC.
            val expected = MTIME_2031 + DAY + TimeZone.getDefault().getOffset((MTIME_2031 + DAY) * MILLIS) / MILLIS
            eventually(SERVER_TIMEOUT) { TestServer.photoMetadata(name).first == expected }
        }
    }

    /**
     * A 16 × 16 JPEG as a camera writes it (the other tests' tiny JPEG has a cut-short table that viewers accept but
     * EXIF writers refuse).
     */
    private fun jpeg(): ByteArray {
        val bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }.toByteArray()
    }

    private companion object {
        const val SIDE = 16
        const val QUALITY = 90
        const val TIMEOUT = 60_000L
        const val SERVER_TIMEOUT = 90_000L
        const val MILLIS = 1000L
        const val DAY = 86_400L
        const val TOLERANCE = 0.001
        const val PARIS_LATITUDE = 48.8566
        const val PARIS_LONGITUDE = 2.3522

        /** 3 March 2031, 12:00 UTC. */
        const val MTIME_2031 = 1_930_305_600L
    }
}
