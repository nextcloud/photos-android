/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.Manifest
import android.os.Build
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry

/** The step after the first login (SPEC §7.18.1). */
const val BACKUP_OFFER = "Back up the photos of this phone?"

/**
 * After a login: answers the backup step with "Not now" when it shows, and returns once the Library is there. The
 * step is offered once per installation, so later logins go straight to the Library.
 */
@OptIn(ExperimentalTestApi::class)
fun ComposeTestRule.skipBackupOffer(timeoutMillis: Long = 60_000) {
    grantNotificationPermission()
    waitUntil(timeoutMillis) { exists(BACKUP_OFFER) || exists("Library") }
    if (exists(BACKUP_OFFER)) {
        onNode(hasText("Not now")).performClick()
        waitUntilAtLeastOneExists(hasText("Library"), timeoutMillis)
    }
}

private fun ComposeTestRule.exists(text: String) = onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

/**
 * Allows notifications as the user would, so the system's question after the backup step (SPEC §7.21) does not cover
 * the app during a test.
 */
fun grantNotificationPermission() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    instrumentation.uiAutomation.grantRuntimePermission(
        instrumentation.targetContext.packageName,
        Manifest.permission.POST_NOTIFICATIONS,
    )
}
