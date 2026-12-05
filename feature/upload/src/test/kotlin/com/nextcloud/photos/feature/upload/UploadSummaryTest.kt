/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import com.nextcloud.photos.core.model.UploadState
import com.nextcloud.photos.core.model.UploadSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadSummaryTest {
    @Test
    fun indicatorShowsOnlyWhileRunningOrFailed() {
        assertFalse(UploadSummary.of(previewUploads.filter { it.state == UploadState.DONE }).visible)
        val summary = UploadSummary.of(previewUploads)
        assertTrue(summary.visible)
        assertEquals(2, summary.active)
        assertEquals(1, summary.failed)
        assertEquals(1, summary.done)
        assertEquals(previewUploads[0].uploadedBytes, summary.uploadedBytes)
    }
}
