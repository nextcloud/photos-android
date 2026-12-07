/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerChecksumsTest {
    @Test
    fun theStrongestKnownChecksumWins() {
        assertEquals(
            ServerChecksum(ChecksumAlgorithm.SHA256, "ab12"),
            ServerChecksums.strongest(listOf("MD5:ff", "SHA256:AB12", "SHA1:00")),
        )
        assertEquals(
            ServerChecksum(ChecksumAlgorithm.SHA1, "00"),
            ServerChecksums.strongest(listOf("ADLER32:1234", "MD5:ff", "SHA1:00")),
        )
        assertEquals(ServerChecksum(ChecksumAlgorithm.MD5, "ff"), ServerChecksums.strongest(listOf("md5:ff")))
    }

    @Test
    fun unknownOrEmptyChecksumsAreNone() {
        assertNull(ServerChecksums.strongest(emptyList()))
        assertNull(ServerChecksums.strongest(listOf("ADLER32:1234", "SHA256:", "SHA1:xyz", "garbage")))
    }
}
