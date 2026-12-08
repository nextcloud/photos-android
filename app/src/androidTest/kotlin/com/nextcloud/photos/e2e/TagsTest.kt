/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.content.Intent
import android.util.Base64
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.MainActivity
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.startsWith
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tags (SPEC §7.10) end to end: a tag created in the viewer's tag picker is given to the photo on the server, and the
 * photo shows under Collections › Tags.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TagsTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val stamp = System.nanoTime()
    private val name = "Tagged-$stamp.jpg"
    private val tag = "e2e tag $stamp"

    @After
    fun cleanUp() {
        TestServer.delete(name)
        TestServer.deleteTag(tag)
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

    @Test
    fun aNewTagGoesToTheServerAndListsThePhoto() {
        // In 2032, so that its tile is the only one of that year.
        TestServer.upload(name, Base64.decode(TINY_JPEG, Base64.DEFAULT), mtime = MTIME_2032)
        val tile = allOf(withContentDescription(startsWith("Photo, ")), withContentDescription(containsString("2032")))
        signedIn().use {
            waitForView(first(tile)).perform(click())
            compose.waitUntilAtLeastOneExists(hasContentDescription("More"), TIMEOUT)
            compose.onNode(hasContentDescription("More")).performClick()
            compose.onNode(hasText("Tags…")).performClick()

            compose.waitUntilAtLeastOneExists(hasText("Find or create a tag"), TIMEOUT)
            compose.waitUntilAtLeastOneExists(
                hasText("Tags are shared with Files and the other Nextcloud apps."),
                TIMEOUT,
            )
            compose.onNode(hasSetTextAction()).performTextInput(tag)
            compose.waitUntilAtLeastOneExists(hasText("Create tag “$tag”"), TIMEOUT)
            compose.onNode(hasText("Create tag “$tag”")).performClick()
            eventually { tag in TestServer.tagsOf(name) }
            compose.onNode(hasText("Done")).performClick()
            pressBack()

            compose.onNode(hasText("Collections")).performClick()
            compose.waitUntilAtLeastOneExists(hasScrollToNodeAction(), TIMEOUT)
            compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Tags"))
            compose.onNode(hasText("Tags")).performClick()
            compose.waitUntilAtLeastOneExists(hasContentDescription(tag, substring = true), TIMEOUT)
            compose.onNode(hasContentDescription(tag, substring = true)).performClick()
            waitForView(first(tile))
        }
    }

    private companion object {
        const val TIMEOUT = 60_000L

        /** 2 March 2032, 12:00 UTC. */
        const val MTIME_2032 = 1_961_841_600L

        /** A 16 × 16 JPEG. */
        const val TINY_JPEG =
            "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNy" +
                "wtQFdBRkxOUlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREyYVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09P" +
                "T09PT09PT09PT09PT09PT09PT0//wAARCAAQABADASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAT/xAAUEA" +
                "EAAAAAAAAAAAAAAAAAAAAA/8QAFQEBAQAAAAAAAAAAAAAAAAAABQb/xAAUEQEAAAAAAAAAAAAAAAAAAAAA/9oADAMB" +
                "AAIRAxEAPwCUAQpH/9k="
    }
}
