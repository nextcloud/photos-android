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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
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
 * Memories end to end (ME-2, ME-4): eight copies of a sample photo make a trip, which shows in Collections › Memories,
 * opens with its photos and plays as a slideshow.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class MemoriesTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val names = (1..TRIP_PHOTOS).map { "E2E memory ${System.currentTimeMillis()} $it.jpg" }

    @Before
    fun setUp() = names.forEach { TestServer.copy("Vineyard.jpg", it) }

    @After
    fun tearDown() = names.forEach { TestServer.delete(it) }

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
    fun aTripOpensAndPlaysAsASlideshow() {
        signedIn().use {
            compose.waitUntilAtLeastOneExists(hasText("Collections"), TIMEOUT)
            compose.onNode(hasText("Collections")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Memories"), TIMEOUT)
            compose.onNode(hasText("Memories")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Trips"), TIMEOUT)

            // A memory opens with its photos, "Play slideshow" and its menu.
            val card = hasContentDescription(" items", substring = true)
            compose.waitUntilAtLeastOneExists(card, TIMEOUT)
            compose.onAllNodes(card)[0].performClick()
            compose.waitUntilAtLeastOneExists(hasContentDescription("Play slideshow"), TIMEOUT)
            // The slideshow never stands still (cross-fades, the slow zoom, the next photo): Compose is never idle
            // while it shows, so its clock is driven by hand; frozen, the controls it opens with stay.
            compose.mainClock.autoAdvance = false
            compose.onNode(hasContentDescription("Play slideshow")).performClick()
            val close = hasContentDescription("Close slideshow")
            advanceUntil { compose.onAllNodes(close).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(close).performClick()
            advanceUntil { compose.onAllNodes(close).fetchSemanticsNodes().isEmpty() }
            compose.mainClock.autoAdvance = true
            compose.waitUntilAtLeastOneExists(hasContentDescription("Play slideshow"), TIMEOUT)
        }
    }

    /** Steps the frozen clock on (and lets the app load in real time) until [condition] holds. */
    private fun advanceUntil(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + TIMEOUT
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "Condition not met within $TIMEOUT ms" }
            compose.mainClock.advanceTimeByFrame()
            Thread.sleep(STEP_MS)
        }
    }

    private companion object {
        const val STEP_MS = 100L
        const val TIMEOUT = 60_000L
        const val TRIP_PHOTOS = 8
    }
}
