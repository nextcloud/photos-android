/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.exif

import android.util.LruCache
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.domain.exif.ExifParser
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.PhotoExif
import com.nextcloud.photos.core.network.PhotoMetadataService
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Camera details for the info pane (SPEC §7.4), read from the server when a photo's info is opened and kept in
 * memory per file version (the ETag), so going back and forth in the viewer asks the server once.
 */
@Singleton
class ExifRepository @Inject constructor(
    private val credentials: AccountCredentialsProvider,
    private val service: PhotoMetadataService,
) {
    private val cache = LruCache<String, PhotoExif>(CACHE_SIZE)

    /**
     * The photo's EXIF; empty for videos, photos without any and others' photos in shared albums (the server reads it
     * only from the user's own files, SH-3); failures are thrown (offline, server errors).
     */
    suspend fun exif(account: Account, item: MediaItem): PhotoExif {
        if (item.kind != MediaKind.IMAGE || !item.isInOwnFiles) return PhotoExif()
        val key = "${account.id}/${item.fileId}/${item.etag}"
        cache.get(key)?.let { return it }
        val tags = service.exifTags(credentials.credentials(account), item.path)
        return ExifParser.parse(tags).also { cache.put(key, it) }
    }

    private companion object {
        const val CACHE_SIZE = 200
    }
}
