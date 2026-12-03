/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos

import org.junit.Assert.assertEquals
import org.junit.Test

class BuildConfigTest {
    @Test
    fun applicationIdWithoutFlavorSuffix() {
        assertEquals(
            "com.nextcloud.android.photos",
            BuildConfig.APPLICATION_ID.removeSuffix(".qa").removeSuffix(".dev"),
        )
    }
}
