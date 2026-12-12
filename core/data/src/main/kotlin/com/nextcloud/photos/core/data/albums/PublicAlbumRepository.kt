/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.albums

import android.content.Context
import android.net.Uri
import com.nextcloud.photos.core.data.media.DeviceExport
import com.nextcloud.photos.core.domain.sharing.PublicAlbumLink
import com.nextcloud.photos.core.model.PublicAlbum
import com.nextcloud.photos.core.model.PublicPhoto
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.PublicAlbumService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Public albums (SH-6): read without an account and nothing kept, as iOS; "Save to device" copies an original into
 * MediaStore like the library's own photos (SPEC §7.3).
 */
@Singleton
class PublicAlbumRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val service: PublicAlbumService,
    private val export: DeviceExport,
) {
    suspend fun album(link: PublicAlbumLink): PublicAlbum = service.album(link.serverUrl, link.token)

    /** Downloads the original of [photo] and saves it on the device; the download is removed afterwards. */
    suspend fun save(link: PublicAlbumLink, photo: PublicPhoto): Uri {
        val file = withContext(Dispatchers.IO) {
            val folder = File(context.cacheDir, DOWNLOADS).apply { mkdirs() }
            val target = File.createTempFile("public", null, folder)
            try {
                download(link, photo, target)
            } catch (e: NetworkException) {
                target.delete()
                throw e
            }
            target
        }
        return try {
            export.save(photo.name, photo.mimeType, photo.captureTime, photo.isVideo, file)
        } finally {
            withContext(Dispatchers.IO) { file.delete() }
        }
    }

    private fun download(link: PublicAlbumLink, photo: PublicPhoto, target: File) {
        val request = Request.Builder().url(service.originalUrl(link.serverUrl, link.token, photo.childName)).build()
        try {
            service.client(link.serverUrl, link.token).newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw NetworkException(NetworkFailure.OTHER, "HTTP ${response.code}", httpStatus = response.code)
                }
                target.outputStream().use { response.body.byteStream().copyTo(it) }
            }
        } catch (e: IOException) {
            throw NetworkException(NetworkFailure.UNREACHABLE, e.message, e)
        }
    }

    private companion object {
        const val DOWNLOADS = "public-albums"
    }
}
