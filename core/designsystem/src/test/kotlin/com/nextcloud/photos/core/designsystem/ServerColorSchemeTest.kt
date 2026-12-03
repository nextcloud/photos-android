/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.designsystem

import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerColorSchemeTest {
    @Test
    fun darkSchemeHasDarkBackground() {
        val light = serverColorScheme(NEXTCLOUD_BLUE, darkTheme = false)
        val dark = serverColorScheme(NEXTCLOUD_BLUE, darkTheme = true)
        assertTrue(light.background.luminance() > dark.background.luminance())
        assertNotEquals(light.primary, dark.primary)
    }
}
