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
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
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
 * Album sharing end to end (SH-1, SH-2): an album is shared with bob (from scripts/test-server.sh) found by search,
 * then gets a public link whose address shows; both reach the server, and bob is removed again.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AlbumSharingTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val album = "$PREFIX${System.currentTimeMillis()}"

    @Before
    fun setUp() {
        // Albums left by earlier runs that did not get to clean up would push the card further down.
        TestServer.albumNames().filter { it.startsWith(PREFIX) }.forEach(TestServer::deleteAlbum)
        TestServer.createAlbum(album)
        eventually { TestServer.albumItemCount(album) == 0 }
    }

    @After
    fun tearDown() = TestServer.deleteAlbum(album)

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
    fun shareWithAUserAndByLink() {
        signedIn().use {
            compose.waitUntilAtLeastOneExists(hasText("Collections"), TIMEOUT)
            compose.onNode(hasText("Collections")).performClick()
            // The card is below the collections rows on the small emulator: scroll to it (it shows once the list
            // was refreshed from the server).
            compose.scrollToItem(hasText(album))
            compose.onNode(hasText(album)).performClick()
            compose.waitUntilAtLeastOneExists(hasContentDescription("Share album"), TIMEOUT)
            compose.onNode(hasContentDescription("Share album")).performClick()

            // Find bob and share with him.
            compose.waitUntilAtLeastOneExists(hasSetTextAction(), TIMEOUT)
            compose.onNode(hasSetTextAction()).performTextInput("bob")
            compose.waitUntilAtLeastOneExists(hasContentDescription("Share with Bob Example"), TIMEOUT)
            compose.onNode(hasContentDescription("Share with Bob Example")).performClick()
            eventually { TestServer.albumCollaborators(album).contains("<id>bob</id>") }

            // A public link: its address shows and the server has it.
            // The sheet's list composes only what is on screen: scroll to the switch.
            compose.onNode(hasTestTag(SHARE_LIST)).performScrollToNode(isToggleable())
            // The server may answer before the sheet is done with bob: one change at a time, the switch waits.
            compose.waitUntilAtLeastOneExists(isToggleable() and isEnabled(), TIMEOUT)
            compose.onNode(isToggleable()).performClick()
            eventually { TestServer.albumCollaborators(album).contains("<type>3</type>") }
            compose.waitUntilAtLeastOneExists(hasText("/index.php/apps/photos/public/", substring = true), TIMEOUT)

            // Stop sharing with bob; the link stays.
            compose.onNode(
                hasTestTag(SHARE_LIST),
            ).performScrollToNode(hasContentDescription("Stop sharing with Bob Example"))
            compose.waitUntilAtLeastOneExists(
                hasContentDescription("Stop sharing with Bob Example") and isEnabled(),
                TIMEOUT,
            )
            compose.onNode(hasContentDescription("Stop sharing with Bob Example")).performClick()
            compose.onNode(hasText("Stop sharing") and hasAnyAncestor(isDialog())).performClick()
            eventually {
                val shared = TestServer.albumCollaborators(album)
                !shared.contains("<id>bob</id>") && shared.contains("<type>3</type>")
            }
        }
    }

    private companion object {
        const val TIMEOUT = 60_000L
        const val SHARE_LIST = "albumShareList"
        const val PREFIX = "E2E shared "
    }
}
