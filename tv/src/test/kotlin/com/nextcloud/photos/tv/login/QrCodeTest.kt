/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.login

import org.junit.Assert.assertEquals
import org.junit.Test

/** The login QR code's text (SPEC §9): the page and the TV's name for the phone app. */
class QrCodeTest {
    private val page = "https://cloud.example.com/index.php/login/v2/flow/abc"

    @Test
    fun theNameIsInTheFragment() {
        assertEquals("$page#tv=Living%20room%20TV", QrCode.loginText(page, "Living room TV"))
        assertEquals(page, QrCode.loginText(page, null))
        assertEquals(page, QrCode.loginText(page, " "))
    }
}
