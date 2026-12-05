/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Sign-in end to end on an emulator against a real Nextcloud (SPEC §5.1, §14): login links with confirmation,
 * self-signed certificates, several accounts. The Login Flow v2 browser hand-off and SSO need a real browser or Files
 * app and stay on the manual test plan.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SignInTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private fun open(link: android.net.Uri): ActivityScenario<MainActivity> = ActivityScenario.launch(
        Intent(
            Intent.ACTION_VIEW,
            link,
        ).setClass(ApplicationProvider.getApplicationContext(), MainActivity::class.java),
    )

    private fun inDialog(text: String): SemanticsMatcher = hasText(text) and hasAnyAncestor(isDialog())

    private fun confirmLogin() {
        compose.waitUntilAtLeastOneExists(hasText("Log in?"), TIMEOUT)
        compose.onNode(inDialog("Log in")).performClick()
    }

    /** Signed in: the Library tab shows (after "Not now" on the backup step of the first login). */
    private fun waitForLibrary() {
        compose.skipBackupOffer()
        compose.waitUntilAtLeastOneExists(hasText("Library"), TIMEOUT)
    }

    /** The current account, as Settings shows it. */
    private fun assertCurrentAccount(server: String) {
        compose.onNode(hasContentDescription("Settings")).performClick()
        compose.waitUntilAtLeastOneExists(hasText(TestServer.label(server), substring = true), TIMEOUT)
    }

    @Test
    fun loginLinkAsksFirstThenSignsIn() {
        val server = TestServer.url
        open(TestServer.loginLink(server)).use {
            confirmLogin()
            waitForLibrary()
            assertCurrentAccount(server)
        }
    }

    @Test
    fun selfSignedServerAsksToTrustTheCertificate() {
        val server = TestServer.tlsUrl
        open(TestServer.loginLink(server)).use {
            confirmLogin()
            compose.waitUntilAtLeastOneExists(hasText("Trust this certificate?"), TIMEOUT)
            compose.waitUntilAtLeastOneExists(hasText("SHA-256", substring = true), TIMEOUT)
            compose.onNode(inDialog("Trust")).performClick()
            waitForLibrary()
            assertCurrentAccount(server)
        }
    }

    @Test
    fun secondAccountThenRemoveTheFirst() {
        val first = TestServer.url
        val second = TestServer.tlsUrl
        open(TestServer.loginLink(first)).use { scenario ->
            confirmLogin()
            waitForLibrary()
            // A second link while the app runs adds a second account (onNewIntent). The app password is created here,
            // off the main thread that onActivity runs on.
            val secondLink = TestServer.loginLink(second)
            scenario.onActivity {
                it.startActivity(Intent(Intent.ACTION_VIEW, secondLink).setClass(it, MainActivity::class.java))
            }
            confirmLogin()
            compose.waitUntilAtLeastOneExists(hasText("Trust this certificate?"), TIMEOUT)
            compose.onNode(inDialog("Trust")).performClick()
            waitForLibrary()

            assertCurrentAccount(second)
            compose.waitUntilAtLeastOneExists(hasText("2 accounts"), TIMEOUT)
            compose.onNode(hasText("2 accounts")).performClick()
            compose.waitUntilAtLeastOneExists(hasText(TestServer.label(first), substring = true), TIMEOUT)
            // Accounts are listed oldest first: remove the first one.
            compose.onAllNodesWithText("Remove")[0].performClick()
            compose.onNode(inDialog("Remove")).performClick()
            compose.waitUntilDoesNotExist(hasText(TestServer.label(first), substring = true), TIMEOUT)
            compose.waitUntilAtLeastOneExists(hasText(TestServer.label(second), substring = true), TIMEOUT)
        }
    }

    private companion object {
        const val TIMEOUT = 30_000L
    }
}
