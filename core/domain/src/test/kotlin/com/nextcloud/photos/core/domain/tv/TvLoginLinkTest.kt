/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The TV's login QR code as the phone reads it (SPEC §9, as photos-apple `TVSetupTests`). */
class TvLoginLinkTest {
    private val page = "https://cloud.example.com/index.php/login/v2/flow/AbC123"

    @Test
    fun theTvsNameTravelsInTheFragment() {
        val text = TvLoginLink.qrText(page, "Living room TV")
        assertEquals("$page#tv=Living%20room%20TV", text)
        assertEquals(TvLoginLink(page, "Living room TV"), TvLoginLink.parse(text))
        assertEquals(TvLoginLink(page, null), TvLoginLink.parse(page))
    }

    @Test
    fun onlyLoginFlowPagesAreAccepted() {
        assertNull(TvLoginLink.parse("https://cloud.example.com/index.php/apps/files"))
        assertNull(TvLoginLink.parse("nc://login/user:alice&password:x&server:https://cloud.example.com"))
        assertNull(TvLoginLink.parse("https://alice:secret@cloud.example.com/login/v2/flow/abc"))
        assertNull(TvLoginLink.parse("https://cloud.example.com/login/v2/flow/abc?redirect=https://evil.example"))
        assertNull(TvLoginLink.parse("javascript:alert(1)"))
        assertTrue(TvLoginLink.parse("https://cloud.example.com/login/v2/flow/abc") != null)
    }

    @Test
    fun aPageMustBelongToTheAccountsServer() {
        val link = TvLoginLink.parse(page)!!
        assertTrue(link.belongsTo("https://cloud.example.com"))
        assertTrue(link.belongsTo("https://CLOUD.example.com/"))
        assertFalse(link.belongsTo("https://cloud.example.org"))
        assertFalse(link.belongsTo("http://cloud.example.com"))
        assertFalse(link.belongsTo("https://cloud.example.com:8443"))
        val sub = TvLoginLink.parse("https://example.com/nextcloud/index.php/login/v2/flow/abc")!!
        assertTrue(sub.belongsTo("https://example.com/nextcloud"))
        assertFalse(sub.belongsTo("https://example.com/other"))
        assertTrue(
            TvLoginLink.parse("https://cloud.example.com:443/login/v2/flow/a")!!.belongsTo("https://cloud.example.com"),
        )
    }

    @Test
    fun theUserIsProposed() {
        assertEquals("$page?user=alice%40example.com", TvLoginLink(page, null).forUser("alice@example.com"))
    }
}
