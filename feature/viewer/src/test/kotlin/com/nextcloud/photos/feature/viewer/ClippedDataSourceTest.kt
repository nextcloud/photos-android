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
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.MotionVideo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class ClippedDataSourceTest {
    // A 100-byte "photo" whose last 40 bytes are the video.
    private val file = ByteArray(100) { it.toByte() }
    private val clip = MotionVideo(offset = 60, length = 40)
    private val uri = Uri.parse("https://cloud.example.com/remote.php/dav/files/alice/PXL_1.MP.jpg")

    private fun source() = ClippedDataSource(ByteArrayDataSource(file), clip)

    private fun ClippedDataSource.readAll(): ByteArray {
        val out = mutableListOf<Byte>()
        val buffer = ByteArray(16)
        while (true) {
            val read = read(buffer, 0, buffer.size)
            if (read == C.RESULT_END_OF_INPUT) return out.toByteArray()
            out += buffer.take(read)
        }
    }

    @Test
    fun thePlayerSeesOnlyTheVideo() {
        val source = source()
        assertEquals(40L, source.open(DataSpec(uri)))
        assertArrayEquals(file.copyOfRange(60, 100), source.readAll())
        source.close()
    }

    @Test
    fun positionsAreRelativeToTheVideo() {
        val source = source()
        assertEquals(10L, source.open(DataSpec.Builder().setUri(uri).setPosition(30).build()))
        assertArrayEquals(file.copyOfRange(90, 100), source.readAll())
        source.close()
        assertEquals(5L, source.open(DataSpec.Builder().setUri(uri).setPosition(2).setLength(5).build()))
        assertArrayEquals(file.copyOfRange(62, 67), source.readAll())
    }

    @Test
    fun positionsAfterTheVideoFail() {
        assertThrows(DataSourceException::class.java) {
            source().open(DataSpec.Builder().setUri(uri).setPosition(40).build())
        }
    }
}
