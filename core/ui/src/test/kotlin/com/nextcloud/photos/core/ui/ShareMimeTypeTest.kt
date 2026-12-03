/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareMimeTypeTest {
    @Test
    fun commonTypeElseTopLevelElseAny() {
        assertEquals("image/jpeg", shareMimeType(listOf("image/jpeg", "image/jpeg")))
        assertEquals("image/*", shareMimeType(listOf("image/jpeg", "image/heic")))
        assertEquals("*/*", shareMimeType(listOf("image/jpeg", "video/mp4")))
    }
}
