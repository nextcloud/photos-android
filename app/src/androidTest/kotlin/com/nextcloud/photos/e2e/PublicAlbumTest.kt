/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.MainActivity
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The public album viewer end to end (SH-6): a public album's web link opens the app without an account; after the
 * link and the http warning, the album shows with its photo, which opens in the viewer.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PublicAlbumTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val album = "Public e2e ${System.nanoTime()}"

    @After
    fun tearDown() = TestServer.deleteAlbum(album)

    @Test
    fun aPublicLinkOpensWithoutAnAccount() {
        val photo = TestServer.photosFolder().keys.first { it.endsWith(".jpg", ignoreCase = true) }
        val token = TestServer.publicAlbum(album, photo)
        val link = Uri.parse("${TestServer.url}/index.php/apps/photos/public/$token")
        ActivityScenario.launch<MainActivity>(
            Intent(
                Intent.ACTION_VIEW,
                link,
            ).setClass(ApplicationProvider.getApplicationContext(), MainActivity::class.java),
        ).use {
            compose.waitUntilAtLeastOneExists(hasText("Open public link"), TIMEOUT)
            compose.onNode(hasText("Open") and hasAnyAncestor(isDialog())).performClick()
            // The test server is plain http.
            if (TestServer.url.startsWith("http://")) {
                compose.waitUntilAtLeastOneExists(hasText("Open anyway"), TIMEOUT)
                compose.onNode(hasText("Open anyway")).performClick()
            }
            compose.waitUntilAtLeastOneExists(hasText(album), TIMEOUT)
            compose.waitUntilAtLeastOneExists(hasContentDescription("Photo, ", substring = true), TIMEOUT)
            compose.onNode(hasContentDescription("Photo, ", substring = true)).performClick()
            compose.waitUntilAtLeastOneExists(hasContentDescription("Save to device"), TIMEOUT)
            compose.onNode(hasContentDescription("Close")).performClick()
        }
    }

    private companion object {
        const val TIMEOUT = 60_000L
    }
}
