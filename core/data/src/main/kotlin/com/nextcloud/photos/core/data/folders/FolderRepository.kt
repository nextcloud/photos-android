/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.folders

import androidx.room.withTransaction
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Folder
import com.nextcloud.photos.core.model.FolderPaths
import com.nextcloud.photos.core.model.FolderView
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.network.folders.FolderService
import com.nextcloud.photos.core.network.folders.RemotePreview
import com.nextcloud.photos.core.network.index.IndexQuery
import com.nextcloud.photos.core.network.index.PhotoIndexService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The Folders and "Shared with you" views (SPEC §7.11, FS-1, FS-2): folders with photos and videos, read from the
 * server when opened and kept in the account's library database, so that a folder opened before shows at once and
 * offline. Photos of a folder that are also in the timeline share its state (favourite, offline).
 */
@Singleton
class FolderRepository @Inject constructor(
    private val databases: LibraryDatabases,
    private val credentials: AccountCredentialsProvider,
    private val service: FolderService,
    private val index: PhotoIndexService,
    private val features: ServerFeaturesRepository,
    private val clock: Clock,
) {
    /** The folder [path] as last read; null before it was listed. */
    fun folder(account: AccountId, view: FolderView, path: String): Flow<Folder?> =
        databases.get(account).folderDao().observe(view.name, FolderPaths.normalize(path))
            .map { it?.toFolder() }
            .distinctUntilChanged()

    /** Its subfolders that hold photos or videos, by name. */
    fun subfolders(account: AccountId, view: FolderView, path: String): Flow<List<Folder>> =
        databases.get(account).folderDao().observeChildren(view.name, FolderPaths.normalize(path))
            .map { rows -> rows.map { it.toFolder() } }
            .distinctUntilChanged()

    /**
     * Reads the folder [path] from the server: its subfolders with photos or videos and its own photos and videos.
     * Deletes still queued stay out.
     */
    suspend fun refresh(account: Account, view: FolderView, path: String) {
        val folderPath = FolderPaths.normalize(path)
        val content = service.content(credentials.credentials(account), folderPath, view == FolderView.SHARED)
        val db = databases.get(account.id)
        val dao = db.folderDao()
        db.withTransaction {
            val previous = dao.get(view.name, folderPath)
            val known = dao.children(view.name, folderPath).associateBy { it.path }
            val own = content.folder.copy(path = folderPath)
                .toEntity(view, FolderPaths.parent(folderPath), previous)
                .copy(parent = previous?.parent ?: FolderPaths.parent(folderPath), contentFetchedAt = clock.millis())
            val subfolders = content.subfolders.map {
                it.toEntity(view, folderPath, known[FolderPaths.normalize(it.path)])
            }
            val deleted = db.outboxDao().pendingDeleteFileIds().toSet()
            val items = content.photos.filterNot { it.fileId in deleted }.map { it.toFolderItem(folderPath) }
            dao.replace(own, subfolders, items)
        }
    }

    /**
     * Reads the mosaic of the subfolders of [path] that have none for their current version (servers without the
     * Photos extended API do not send it): up to four of the newest photos in each folder or below it.
     */
    suspend fun loadPreviews(account: Account, view: FolderView, path: String) {
        val dao = databases.get(account.id).folderDao()
        val missing = dao.children(view.name, FolderPaths.normalize(path)).filter { it.previewsEtag != it.etag }
        if (missing.isEmpty()) return
        val credentials = credentials.credentials(account)
        val mimes = features.observe(account.id).first()?.photos?.imageMimes ?: PhotosConfig.DEFAULT_IMAGE_MIMES
        for (folder in missing) {
            val photos = runCatching {
                index.page(credentials, folder.path, mimes, IndexQuery.All, after = null, limit = MOSAIC_SIZE).items
            }.getOrNull() ?: continue
            dao.setPreviews(
                view = view.name,
                path = folder.path,
                previews = photos.map { RemotePreview(it.fileId, it.etag) }.encode(),
                etag = folder.etag,
            )
        }
    }

    private companion object {
        const val MOSAIC_SIZE = 4
    }
}
