/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.organize

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.domain.organize.RenamePattern
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MetadataEditResult
import com.nextcloud.photos.core.model.MetadataEditing
import com.nextcloud.photos.core.model.MetadataProblem
import com.nextcloud.photos.core.network.FileOperations
import com.nextcloud.photos.core.network.NetworkException
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Renames photos in their folders (SPEC §7.16 batch rename, as iOS `SessionModel.rename`, §16.4.2): a `MOVE` with
 * `If-Match` per file, one after the other, never over another file. The video of a Live Photo gets its photo's new
 * name. The index follows at once; the result names what was not renamed and why, and carries the old names for Undo
 * (which is a rename back).
 */
@Singleton
class FileRenamer @Inject constructor(
    private val databases: LibraryDatabases,
    private val library: LibraryRepository,
    private val credentials: AccountCredentialsProvider,
    private val files: FileOperations,
) {
    /** The names of the index's files in each of [folders] (other files' names count as taken). */
    suspend fun existingNames(account: Account, folders: Set<String>): Map<String, Set<String>> {
        val dao = databases.get(account.id).mediaDao()
        return folders.associateWith { folder ->
            dao.pathsBelow(folder).map { it.removePrefix("$folder/") }.filterNot { '/' in it }.toSet()
        }
    }

    /** Renames each file of [names] (file id to new name); [onProgress] gets done and total. */
    suspend fun rename(
        account: Account,
        names: Map<Long, String>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): MetadataEditResult {
        if (names.isEmpty()) return MetadataEditResult()
        val items = library.items(account.id, names.keys.toList()).associateBy { it.fileId }
        val problems = mutableListOf<Pair<String, MetadataProblem>>()
        val undo = LinkedHashMap<Long, String>()
        var changed = 0
        // Live Photo videos renamed with their photo.
        val followed = mutableSetOf<Long>()
        val ordered = names.entries.sortedBy { it.key }
        for ((index, entry) in ordered.withIndex()) {
            val (fileId, newName) = entry
            onProgress(index + 1, ordered.size)
            val item = items[fileId]?.takeIf { it.name != newName && fileId !in followed } ?: continue
            val problem = if (MetadataEditing.canRename(
                    item,
                )
            ) {
                move(account, item, newName)
            } else {
                MetadataProblem.READ_ONLY
            }
            if (problem != null) {
                problems += item.name to problem
            } else {
                undo[fileId] = item.name
                changed++
                renameVideo(account, item, newName)?.let { (videoId, oldName) ->
                    undo.putIfAbsent(videoId, oldName)
                    followed += videoId
                }
            }
        }
        return MetadataEditResult(changed = changed, problems = problems, undoNames = undo)
    }

    /** The Live Photo's video gets the photo's new name with its own extension; returns its id and old name. */
    private suspend fun renameVideo(account: Account, item: MediaItem, newName: String): Pair<Long, String>? {
        val peer = item.livePhotoPeer?.takeIf { item.isLivePhoto } ?: return null
        val video = library.items(account.id, listOf(peer)).firstOrNull() ?: return null
        val videoName = RenamePattern.join(RenamePattern.baseName(newName), RenamePattern.extension(video.name))
        if (video.name == videoName) return null
        return if (move(account, video, videoName) == null) peer to video.name else null
    }

    /** One file: MOVE in its folder, then its row in the index; null when it worked. */
    private suspend fun move(account: Account, item: MediaItem, newName: String): MetadataProblem? {
        val folder = item.path.substringBeforeLast('/', "")
        val target = "$folder/$newName"
        return try {
            files.rename(credentials.credentials(account), item.path, target, item.etag.takeIf(String::isNotEmpty))
            databases.get(account.id).mediaDao().rename(item.fileId, target, newName)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: NetworkException) {
            PhotosLog.w(TAG, "Renaming ${item.fileId} failed", e)
            when (e.httpStatus) {
                HTTP_PRECONDITION_FAILED -> MetadataProblem.CHANGED_ON_SERVER
                HTTP_CONFLICT -> MetadataProblem.NAME_TAKEN
                else -> MetadataProblem.FAILED
            }
        }
    }

    private companion object {
        const val TAG = "FileRenamer"
        const val HTTP_PRECONDITION_FAILED = 412
        const val HTTP_CONFLICT = 409
    }
}
