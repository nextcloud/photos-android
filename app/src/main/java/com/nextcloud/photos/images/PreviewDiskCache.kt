/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.images

import coil3.ImageLoader
import coil3.disk.DiskCache
import com.nextcloud.photos.core.data.storage.PreviewCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coil's disk cache for previews with a limit that can change while the app runs (Settings › Storage, SPEC §5.4):
 * [resize] closes the cache and opens it again with the new limit, which trims it at once. Loads that were writing at
 * that moment are not cached.
 */
class ResizableDiskCache(private val folder: Path, maxBytes: Long) : DiskCache {
    @Volatile
    private var delegate: DiskCache = open(maxBytes)

    @Synchronized
    fun resize(maxBytes: Long) {
        if (maxBytes == delegate.maxSize) return
        delegate.shutdown()
        delegate = open(maxBytes)
    }

    private fun open(maxBytes: Long): DiskCache = DiskCache.Builder().directory(folder).maxSizeBytes(maxBytes).build()

    override val size: Long get() = delegate.size
    override val maxSize: Long get() = delegate.maxSize
    override val directory: Path get() = delegate.directory
    override val fileSystem: FileSystem get() = delegate.fileSystem

    override fun openSnapshot(key: String): DiskCache.Snapshot? = delegate.openSnapshot(key)

    override fun openEditor(key: String): DiskCache.Editor? = delegate.openEditor(key)

    override fun remove(key: String): Boolean = delegate.remove(key)

    override fun clear() = delegate.clear()

    override fun shutdown() = delegate.shutdown()
}

/** [PreviewCache] on the image loader's disk and memory caches. */
@Singleton
class CoilPreviewCache @Inject constructor(
    private val diskCache: ResizableDiskCache,
    private val imageLoader: dagger.Lazy<ImageLoader>,
) : PreviewCache {
    override suspend fun bytes(): Long = withContext(Dispatchers.IO) { diskCache.size }

    override suspend fun clear() {
        withContext(Dispatchers.IO) { diskCache.clear() }
        imageLoader.get().memoryCache?.clear()
    }
}
