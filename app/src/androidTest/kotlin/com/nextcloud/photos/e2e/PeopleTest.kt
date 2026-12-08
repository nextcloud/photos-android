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
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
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
 * People (SPEC §7.9) end to end: Collections › People lists Recognize's people, a person opens with their photos, and
 * a rename reaches the server. Needs `RECOGNIZE=1 scripts/test-server.sh`; skipped on servers without Recognize (CI).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PeopleTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val renamed = "Anna ${System.nanoTime()}"
    private lateinit var key: String

    @Before
    fun recognize() {
        key = TestServer.assumeRecognizeFaces()
    }

    @After
    fun nameBack() {
        if (::key.isInitialized && renamed in TestServer.people(key)) {
            TestServer.renamePerson(key, renamed, TestServer.ANNA)
        }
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
    fun aPersonOpensAndARenameReachesTheServer() {
        signedIn().use {
            compose.onNode(hasText("Collections")).performClick()
            compose.waitUntilAtLeastOneExists(hasScrollToNodeAction(), TIMEOUT)
            compose.waitUntilAtLeastOneExists(hasText("People"), TIMEOUT)
            compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("People"))
            compose.onNode(hasText("People")).performClick()

            compose.waitUntilAtLeastOneExists(hasContentDescription("Anna, 2 photos"), TIMEOUT)
            compose.onNode(hasContentDescription("Anna, 2 photos")).performClick()
            compose.waitUntilAtLeastOneExists(hasContentDescription("Photo, ", substring = true), TIMEOUT)

            compose.onNode(hasContentDescription("Person")).performClick()
            compose.onNode(hasText("Rename…")).performClick()
            compose.waitUntilAtLeastOneExists(hasSetTextAction(), TIMEOUT)
            compose.onNode(hasSetTextAction()).performTextClearance()
            compose.onNode(hasSetTextAction()).performTextInput(renamed)
            compose.onNode(hasText("Save")).performClick()
            eventually { renamed in TestServer.people(key) }
            compose.waitUntilAtLeastOneExists(hasText(renamed), TIMEOUT)
        }
    }

    private companion object {
        const val TIMEOUT = 60_000L
    }
}
