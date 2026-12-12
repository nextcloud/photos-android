/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.albums

import com.nextcloud.photos.core.database.library.AlbumActivityBaselineEntity
import com.nextcloud.photos.core.database.library.AlbumActivityEntity
import com.nextcloud.photos.core.database.library.LibraryDatabase
import com.nextcloud.photos.core.domain.albums.AlbumActivityEvents
import com.nextcloud.photos.core.domain.sharing.SharedAlbums
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.network.RemoteAlbum

/**
 * Records the activity in shared albums (SH-9, as iOS `SharedAlbumActivity.record`) while a listing of the albums is
 * written: [before] is taken first, [record] after the listing is written. An unseen entry of an album is extended,
 * not repeated; entries of albums that are gone go, seen ones after 30 days.
 */
internal object AlbumActivityRecorder {
    private const val OWN = "own"
    private const val SHARED = "shared"
    private const val RETENTION_MS = 30L * 24 * 3600 * 1000

    /** The stored counts by server name: the larger of the listing's and the photos here (queued adds included). */
    class Before(val counts: Map<String, Int>, val ownBaseline: Boolean, val sharedBaseline: Boolean)

    suspend fun before(db: LibraryDatabase): Before {
        val here = db.albumItemDao().counts().associate { it.albumId to it.count }
        val counts = db.albumDao().all().filter { !it.deleted && it.remoteName != null }.associate { album ->
            val local = if (album.contentFetchedAt != null) here[album.id] ?: 0 else 0
            album.remoteName.orEmpty() to maxOf(album.itemCount, local)
        }
        val dao = db.albumActivityDao()
        return Before(counts, dao.hasBaseline(OWN), dao.hasBaseline(SHARED))
    }

    suspend fun record(
        db: LibraryDatabase,
        before: Before,
        own: List<RemoteAlbum>,
        shared: List<RemoteAlbum>,
        now: Long,
    ) {
        val ownListed = own.map { album ->
            val people = album.collaborators.any { it.type != AlbumCollaborator.Type.LINK }
            AlbumActivityEvents.Listed(album.name, album.name, null, album.itemCount ?: 0, false, people)
        }
        val sharedListed = shared.map { album ->
            val owner = album.collaborators.firstOrNull()
            AlbumActivityEvents.Listed(
                key = album.name,
                title = SharedAlbums.title(album.name, owner?.id),
                owner = owner?.label?.ifEmpty { null } ?: owner?.id,
                count = album.itemCount ?: 0,
                sharedWithMe = true,
            )
        }
        val events = AlbumActivityEvents.events(before.counts, ownListed, !before.ownBaseline) +
            AlbumActivityEvents.events(before.counts, sharedListed, !before.sharedBaseline)
        val dao = db.albumActivityDao()
        if (events.isNotEmpty()) {
            val ids = db.albumDao().all().filter { !it.deleted }.associate { it.remoteName to it.id }
            for (event in events) {
                val albumId = ids[event.key] ?: continue
                val open = dao.latestUnseen(albumId)
                if (open != null) {
                    dao.update(open.copy(added = open.added + event.added, title = event.title, detectedAt = now))
                } else {
                    dao.insert(
                        AlbumActivityEntity(
                            albumId = albumId,
                            title = event.title,
                            ownerName = event.owner,
                            added = event.added,
                            isNewAlbum = event.newAlbum,
                            detectedAt = now,
                        ),
                    )
                }
            }
        }
        dao.setBaseline(AlbumActivityBaselineEntity(OWN))
        dao.setBaseline(AlbumActivityBaselineEntity(SHARED))
        dao.prune(now - RETENTION_MS)
    }
}
