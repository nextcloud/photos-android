/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.MainActivity
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Albums shared with the user end to end (SH-3): bob (from scripts/test-server.sh) shares an album with admin; it shows
 * in Collections under "Shared with you" with bob as its owner, opens with bob's photo, and admin leaves it, which the
 * server then has.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SharedAlbumsTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val album = "E2E from bob ${System.currentTimeMillis()}"

    @Before
    fun setUp() = TestServer.shareAlbumFromBob(album)

    @After
    fun tearDown() = TestServer.deleteBobsAlbum(album)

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

    @Test
    fun aSharedAlbumOpensAndIsLeft() {
        signedIn().use {
            compose.waitUntilAtLeastOneExists(hasText("Collections"), TIMEOUT)
            compose.onNode(hasText("Collections")).performClick()
            // The shared albums come after the own ones: scroll to it.
            eventually {
                runCatching {
                    compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(album))
                }.isSuccess
            }
            compose.onNode(hasText("Shared with you")).assertExists()
            compose.onNode(hasText(album)).performClick()

            // Bob's album: his name in the header and his photo in the grid.
            compose.waitUntilAtLeastOneExists(hasText("Shared by Bob Example"), TIMEOUT)
            compose.waitUntilAtLeastOneExists(hasText("1 item", substring = true), TIMEOUT)
            // Not the user's to share.
            compose.onNode(hasContentDescription("Share album")).assertDoesNotExist()

            compose.onNode(hasContentDescription("Album options")).performClick()
            compose.onNode(hasText("Leave album")).performClick()
            compose.onNode(hasText("Leave album") and hasAnyAncestor(isDialog())).performClick()
            eventually { !TestServer.bobsAlbumCollaborators(album).contains("<id>admin</id>") }
        }
    }

    private companion object {
        const val TIMEOUT = 60_000L
    }
}
