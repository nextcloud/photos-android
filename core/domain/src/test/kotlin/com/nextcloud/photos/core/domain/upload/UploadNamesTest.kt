/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.upload

import org.junit.Assert.assertEquals
import org.junit.Test

class UploadNamesTest {
    @Test
    fun firstAttemptKeepsTheName() {
        assertEquals("IMG_1.jpg", UploadNames.candidate("IMG_1.jpg", 1))
    }

    @Test
    fun collisionsGetANumberBeforeTheExtension() {
        assertEquals("IMG_1 (2).jpg", UploadNames.candidate("IMG_1.jpg", 2))
        assertEquals("IMG_1 (3).jpg", UploadNames.candidate("IMG_1.jpg", 3))
        assertEquals("archive.tar (2).gz", UploadNames.candidate("archive.tar.gz", 2))
        assertEquals("README (2)", UploadNames.candidate("README", 2))
    }

    @Test
    fun sanitizesNamesTheServerRejects() {
        assertEquals("a_b_c.jpg", UploadNames.sanitize("a/b\\c.jpg"))
        assertEquals("hidden.jpg", UploadNames.sanitize(".hidden.jpg"))
        assertEquals(UploadNames.FALLBACK, UploadNames.sanitize("  "))
        assertEquals("what_.jpg", UploadNames.sanitize("what?.jpg"))
    }

    @Test
    fun buildsPathsInFolders() {
        assertEquals("/Photos/a.jpg", UploadNames.path("/Photos/", "a.jpg"))
        assertEquals("/a.jpg", UploadNames.path("/", "a.jpg"))
    }

    @Test
    fun normalizesFolders() {
        assertEquals("/Photos/2026", UploadNames.normalizeFolder("Photos//2026/"))
        assertEquals("/", UploadNames.normalizeFolder(""))
        assertEquals("/a", UploadNames.normalizeFolder("/../a/."))
    }
}
