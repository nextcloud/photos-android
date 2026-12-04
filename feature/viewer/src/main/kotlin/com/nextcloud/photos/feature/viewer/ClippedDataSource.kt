/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.nextcloud.photos.core.model.MotionVideo

/**
 * The video inside a motion photo as a file of its own (SPEC §5.4): position 0 is [MotionVideo.offset] of the photo.
 * Over HTTP, the player then asks only for the video's bytes (Range requests), never for the photo before it.
 */
@OptIn(UnstableApi::class)
internal class ClippedDataSource(private val upstream: DataSource, private val clip: MotionVideo) : DataSource {
    override fun addTransferListener(transferListener: TransferListener) =
        upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val remaining = clip.length - dataSpec.position
        if (dataSpec.position < 0 || remaining <= 0) {
            throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        }
        val length = if (dataSpec.length == C.LENGTH_UNSET.toLong()) remaining else minOf(dataSpec.length, remaining)
        upstream.open(dataSpec.buildUpon().setPosition(clip.offset + dataSpec.position).setLength(length).build())
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = upstream.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() = upstream.close()

    class Factory(private val upstream: DataSource.Factory, private val clip: MotionVideo) : DataSource.Factory {
        override fun createDataSource(): DataSource = ClippedDataSource(upstream.createDataSource(), clip)
    }
}
