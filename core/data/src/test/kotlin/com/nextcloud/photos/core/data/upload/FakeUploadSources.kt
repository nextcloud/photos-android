/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import com.nextcloud.photos.core.network.upload.UploadContent
import java.io.ByteArrayInputStream
import java.io.InputStream

/** Files on the "device" by URI; [persistable] URIs keep their permission, others are copied ("staged"). */
class FakeUploadSources : UploadSources {
    val files = mutableMapOf<String, ByteArray>()
    val persistable = mutableSetOf<String>()
    val released = mutableListOf<String>()
    val opened = mutableListOf<Long>()

    fun add(uri: String, size: Int, persist: Boolean = true): ByteArray {
        val bytes = ByteArray(size) { (it % BYTE).toByte() }
        files[uri] = bytes
        if (persist) persistable += uri
        return bytes
    }

    override fun describe(uri: String): SourceInfo? = files[uri]?.let {
        SourceInfo(uri.substringAfterLast('/'), "image/jpeg", it.size.toLong(), MODIFIED)
    }

    override fun persist(uri: String): Boolean = uri in persistable

    override suspend fun stage(uri: String): String {
        val copy = "file:///staging/" + uri.substringAfterLast('/')
        files[copy] = files[uri] ?: throw SourceUnreadableException("gone")
        return copy
    }

    override fun content(uri: String, length: Long): UploadContent = object : UploadContent {
        override val length: Long = length

        override fun open(offset: Long): InputStream {
            opened += offset
            val bytes = files[uri] ?: throw SourceUnreadableException("gone")
            return ByteArrayInputStream(bytes, offset.toInt(), bytes.size - offset.toInt())
        }
    }

    override fun newStagingFile(): java.io.File = java.io.File.createTempFile("staged", null)

    override fun release(uri: String, staged: Boolean) {
        released += uri
        if (staged) files.remove(uri)
    }

    companion object {
        const val MODIFIED = 1_700_000_000L
        private const val BYTE = 251
    }
}
