/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * An own album of the Photos app (SPEC §7.5, as iOS §7.5 AL-1). Times are epoch seconds.
 *
 * @param id local id; stays the same when the album is renamed, also before the server has it
 * @param name the album's name, which is also its title for own albums
 * @param itemCount photos and videos in it
 * @param cover the photo shown on its card and header (AL-1, AL-7): the one chosen in the app (the shared covers file,
 *   SPEC §11), else the server's `nc:cover`, else its `nc:last-photo`; null for an empty album
 * @param dateStart earliest modification time of its files (the server's `nc:dateRange`)
 * @param synced false while its creation, rename or other change has not reached the server yet
 * @param availableOffline the user made it available offline (AL-8, SPEC §7.19)
 * @param description the album's description (AL-3, AL-7; Photos with the extended API only, else empty)
 * @param lastModified when the album last changed (epoch seconds; Photos with the extended API only)
 * @param coverChosen the cover was chosen by the user (in this app, on iOS or on the web), not picked by the server
 * @param owner who shared the album with the user (SH-3); null for the user's own albums. [name] is then the title
 *   without the server's `" (<owner>)"` suffix
 * @param collaborators who an own album is shared with (SH-1, SH-2), as last read from the server
 */
data class Album(
    val id: Long,
    val name: String,
    val location: String = "",
    val itemCount: Int = 0,
    val cover: AlbumCover? = null,
    val dateStart: Long? = null,
    val dateEnd: Long? = null,
    val synced: Boolean = true,
    val availableOffline: Boolean = false,
    val description: String = "",
    val lastModified: Long? = null,
    val coverChosen: Boolean = false,
    val owner: AlbumOwner? = null,
    val collaborators: List<AlbumCollaborator> = emptyList(),
    /** The album's smart filters (AL-6), as last read from the server. */
    val filters: AlbumFilters = AlbumFilters(),
) {
    /** Another user shared it with the user (SH-3): photos can be added and the user's own removed, nothing else. */
    val sharedWithMe: Boolean get() = owner != null
}

/** The user who shared an album with the user (SH-3): the only collaborator the server lists on such an album. */
data class AlbumOwner(val id: String, val displayName: String)

/** The photo on an album's card; [etag] and [blurHash] are known once the photo is in the index or the album. */
data class AlbumCover(val fileId: Long, val etag: String = "", val blurHash: String? = null)

/** Why an add to an album left out some files (AL-4): only the user's own files can be added. */
data class AlbumAddResult(val added: Int, val notOwn: Int)

/**
 * The order of the album list (AL-1, as iOS `AlbumSortOrder`); [key] is the value of the Photos user setting
 * `albumsSortOrder` the web app shares.
 */
enum class AlbumSortOrder(val key: String) {
    /** Recently changed albums first; needs the album modification times of Photos with the extended API. */
    RECENT("recent"),
    NAME("name"),

    /** By the date of their newest photo, newest first. */
    DATE("date"),
    ;

    companion object {
        val DEFAULT = RECENT

        fun fromKey(key: String?): AlbumSortOrder? = entries.firstOrNull { it.key == key }
    }
}

/** The order of an album's photos (AL-2, Photos user setting `albumPhotosSortOrder`): oldest first by default. */
enum class AlbumPhotosSortOrder(val key: String) {
    OLDEST("oldest"),
    NEWEST("newest"),
    ;

    companion object {
        val DEFAULT = OLDEST

        fun fromKey(key: String?): AlbumPhotosSortOrder? = entries.firstOrNull { it.key == key }
    }
}
