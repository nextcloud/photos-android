/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.Serializable

/**
 * A new capture time and/or position for one photo (SPEC §7.16 metadata editing, as iOS `MetadataEdit`, §16.4.2).
 * Times are epoch seconds.
 *
 * @param serverTime the new `nc:metadata-photos-original_date_time`; null leaves the date
 * @param captureTime the new capture instant as the app shows it (with [captureOffset]); set with [serverTime]
 * @param captureOffset the UTC offset (seconds) of the place the photo was taken; null when unknown
 * @param localTime the new wall-clock time read as UTC, as written into the file's EXIF `DateTimeOriginal` on
 *   servers without metadata editing; set with [serverTime]
 * @param latitude new position in decimal degrees, with [longitude]
 * @param removeLocation removes the position instead
 */
@Serializable
data class MetadataEdit(
    val fileId: Long,
    val serverTime: Long? = null,
    val captureTime: Long? = null,
    val captureOffset: Int? = null,
    val localTime: Long? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val removeLocation: Boolean = false,
) {
    val changesDate: Boolean get() = serverTime != null
    val changesLocation: Boolean get() = removeLocation || (latitude != null && longitude != null)
    val isEmpty: Boolean get() = !changesDate && !changesLocation
}

/** Why a photo's date or place can't be changed (SPEC §7.16, as iOS `BatchFixProblem`). */
enum class MetadataProblem {
    /** Not the user's own file, or one they may not change: shared with them, in an album shared with them. */
    READ_ONLY,

    /** The server has no metadata editing (before Nextcloud 35) and the app can't write this format's EXIF. */
    UNSUPPORTED_FORMAT,

    /** The file changed on the server since the index read it (412). */
    CHANGED_ON_SERVER,

    /** The server or the connection failed. */
    FAILED,

    /** Another file in the folder already has the new name (rename). */
    NAME_TAKEN,
}

/** What a batch date or place change did, and the edits that take it back (iOS `BatchFixResult`). */
data class MetadataEditResult(
    val changed: Int = 0,
    /** File name and why, for each photo that was not changed. */
    val problems: List<Pair<String, MetadataProblem>> = emptyList(),
    /** The edits that put back what changed; empty when nothing changed. */
    val undo: List<MetadataEdit> = emptyList(),
    /** The changes were written into the files (new versions), as the server has no metadata editing. */
    val rewroteFiles: Boolean = false,
    /** A rename's undo: the previous name by file id (Live Photo videos too). */
    val undoNames: Map<Long, String> = emptyMap(),
) {
    val canUndo: Boolean get() = undo.isNotEmpty() || undoNames.isNotEmpty()
}

/** Who may change a photo's date and place (SPEC §7.16). */
object MetadataEditing {
    /** Nextcloud 35 brought metadata editing (Photos' `MetadataPropPatchPlugin`); older servers refuse it with 500. */
    const val MIN_SERVER_MAJOR = 35

    /**
     * Only the user's own files they may change (`oc:permissions` with W): not files shared with them, not others'
     * photos in albums shared with them (SH-3). Archived files are own files and can be changed.
     */
    fun canEdit(item: MediaItem, userId: String): Boolean = item.isInOwnFiles &&
        item.mountType.isNullOrEmpty() &&
        (item.ownerId == null || item.ownerId == userId) &&
        item.permissions?.contains(WRITE_PERMISSION) != false

    /**
     * Who may rename a photo (SPEC §7.16, as iOS `canRename`): the user's own files with the rename permission (N);
     * in a folder shared with them also the move permission (V). Not others' photos in albums shared with them.
     */
    fun canRename(item: MediaItem): Boolean {
        val permissions = item.permissions
        return item.isInOwnFiles &&
            permissions?.contains(RENAME_PERMISSION) != false &&
            (item.mountType.isNullOrEmpty() || permissions?.contains(MOVE_PERMISSION) == true)
    }

    private const val WRITE_PERMISSION = 'W'
    private const val RENAME_PERMISSION = 'N'
    private const val MOVE_PERMISSION = 'V'
}

/**
 * What the metadata sheet opens on (SPEC §7.16): the capture date and time, the place, the file names, or places from a
 * GPS track.
 */
enum class MetadataEditMode { DATE, PLACE, RENAME, TRACK }
