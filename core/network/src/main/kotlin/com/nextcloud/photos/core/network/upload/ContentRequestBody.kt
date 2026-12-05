/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.upload

import kotlinx.coroutines.Job
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException

/**
 * [length] bytes of [content] from [offset] as a request body. Reports the bytes written to [onProgress] and stops with
 * an [IOException] when [job] was cancelled, so a cancelled upload does not send the rest of a large chunk.
 */
internal class ContentRequestBody(
    private val content: UploadContent,
    private val offset: Long,
    private val length: Long,
    private val job: Job?,
    private val onProgress: (Long) -> Unit,
) : RequestBody() {
    override fun contentType(): MediaType = OCTET_STREAM

    override fun contentLength(): Long = length

    override fun writeTo(sink: BufferedSink) {
        content.open(offset).use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            var written = 0L
            var lastReported = 0L
            while (written < length) {
                if (job?.isActive == false) throw IOException("Upload cancelled")
                val read = input.read(buffer, 0, minOf(BUFFER_SIZE.toLong(), length - written).toInt())
                if (read < 0) throw IOException("The file ended after $written of $length bytes")
                sink.write(buffer, 0, read)
                written += read
                if (written - lastReported >= REPORT_EVERY || written == length) {
                    lastReported = written
                    onProgress(written)
                }
            }
        }
    }

    private companion object {
        val OCTET_STREAM = "application/octet-stream".toMediaType()
        const val BUFFER_SIZE = 64 * 1024
        const val REPORT_EVERY = 256L * 1024
    }
}
