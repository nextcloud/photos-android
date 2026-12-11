/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.images

import android.os.Build
import android.os.Trace
import coil3.EventListener
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.nextcloud.android.common.ui.image.model.NextcloudPreviewRequest
import com.nextcloud.android.common.ui.image.model.PreviewSize

/**
 * "Tap → viewer shows the 1024 preview" (SPEC §13: < 150 ms cached) as an async trace section [SECTION]: it starts when
 * a photo is opened and ends when Coil has the photo's 1024 preview. The Macrobenchmark `ViewerBenchmark` reads it with
 * `TraceSectionMetric`. Trace sections cost nothing while nobody records a trace; they need API 29.
 */
object ViewerOpenTrace {
    const val SECTION = "PhotosViewerOpen"

    @Volatile
    private var open: Long? = null

    fun begin(fileId: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !Trace.isEnabled()) return
        open?.let { Trace.endAsyncSection(SECTION, cookie(it)) }
        open = fileId
        Trace.beginAsyncSection(SECTION, cookie(fileId))
    }

    private fun end(fileId: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || open != fileId) return
        open = null
        Trace.endAsyncSection(SECTION, cookie(fileId))
    }

    private fun cookie(fileId: Long) = fileId.hashCode()

    /** Ends the section when the opened photo's 1024 preview has loaded (from the memory cache, disk or server). */
    val listener = object : EventListener() {
        override fun onSuccess(request: ImageRequest, result: SuccessResult) {
            val preview = request.data as? NextcloudPreviewRequest ?: return
            if (preview.size == PreviewSize.LARGE) end(preview.fileId)
        }
    }
}
