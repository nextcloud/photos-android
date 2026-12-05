/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.storage

/**
 * The preview cache on disk, shared by all accounts (SPEC §5.4; the cache key holds the account). Its limit is the
 * setting `previewCacheLimit`. Provided by the app, which owns the image loader.
 */
interface PreviewCache {
    /** Bytes it takes now. */
    suspend fun bytes(): Long

    /** "Clear cache": empties it on disk and in memory. */
    suspend fun clear()
}
