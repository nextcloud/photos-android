/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.sharing

import com.nextcloud.android.common.ui.network.auth.ServerCredentials
import com.nextcloud.photos.core.network.ClientCredentials
import org.junit.Assert.assertEquals
import org.junit.Test

class ShareTargetTest {
    @Test
    fun internalLinkOpensTheFileInNextcloud() {
        assertEquals(
            "https://cloud.example.com/index.php/f/42",
            ShareTarget.internalLink("https://cloud.example.com/", 42),
        )
        assertEquals(
            "https://example.com/nextcloud/index.php/f/7",
            ShareTarget.internalLink("https://example.com/nextcloud", 7),
        )
    }

    @Test
    fun sourceIsTheFileId() = assertEquals("42", ShareTarget.sourceId(42))

    @Test
    fun ownLoginUsesTheLoginNameAndAppPassword() = assertEquals(
        ServerCredentials("https://cloud.example.com", "alice@example.com", "app-password"),
        ShareTarget.serverCredentials(
            ClientCredentials.Basic("https://cloud.example.com", "alice", "alice@example.com", "app-password"),
        ),
    )

    @Test
    fun singleSignOnHasNoPassword() = assertEquals(
        ServerCredentials("https://cloud.example.com", "alice", ""),
        ShareTarget.serverCredentials(ClientCredentials.Sso("https://cloud.example.com", "alice", "alice@cloud")),
    )
}
