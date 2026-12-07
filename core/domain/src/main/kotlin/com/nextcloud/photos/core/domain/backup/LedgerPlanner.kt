/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupSkipReason
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.DateSubfolders
import com.nextcloud.photos.core.model.DeviceFolder
import com.nextcloud.photos.core.model.DeviceMedia
import com.nextcloud.photos.core.model.FilenameRules
import java.util.Locale
import java.util.TimeZone

/**
 * What decides the ledger rows of a pass: the backed-up folders, "Upload existing photos", when each folder's backup
 * began, and the server's file name rules (SPEC §7.18.2, §7.18.3).
 *
 * @param folders the folders that are on
 * @param folderSince per folder ([FolderKey]), the time in seconds its first pass ran: what was added to MediaStore up
 *   to then is "existing"
 */
data class LedgerScope(
    val folders: List<BackupFolder>,
    val uploadExisting: Boolean,
    val folderSince: Map<FolderKey, Long> = emptyMap(),
    val rules: FilenameRules = FilenameRules(),
    val serverMajorVersion: Int? = null,
    val locale: Locale = Locale.getDefault(),
    val zone: TimeZone = TimeZone.getDefault(),
) {
    data class FolderKey(val volume: String, val relativePath: String) {
        companion object {
            fun of(folder: BackupFolder) = FolderKey(folder.volume, folder.relativePath.lowercase(Locale.ROOT))
        }
    }

    val volumes: Set<String> get() = folders.mapTo(LinkedHashSet()) { it.volume }

    /**
     * The backed-up folder a file belongs to: the outermost folder that is on and holds it (a folder takes its
     * subfolders along, as in the Files app), if it backs up this kind of file.
     */
    fun folderOf(volume: String, relativePath: String, video: Boolean): BackupFolder? {
        val path = relativePath.trimEnd('/') + "/"
        val folder = folders
            .filter { it.volume == volume && path.startsWith(it.relativePath.trimEnd('/') + "/", ignoreCase = true) }
            .minByOrNull { it.relativePath.length } ?: return null
        return folder.takeIf { if (video) it.videos else it.photos }
    }

    /**
     * What the rows of [volume] depend on; another signature makes the next pass a [ScanMode.FULL] one, which assigns
     * every waiting row again.
     */
    fun signature(volume: String): String = buildList {
        folders.filter { it.volume == volume }.sortedBy { it.relativePath.lowercase(Locale.ROOT) }.forEach {
            val path = it.relativePath.lowercase(Locale.ROOT)
            add("$path|${it.photos}|${it.videos}|${it.remotePath}|${it.dateSubfolders}")
        }
        add("existing=$uploadExisting")
        add("rules=${rules.hashCode()}|$serverMajorVersion")
        add("zone=${zone.id}|$locale")
    }.joinToString("\n")

    companion object {
        /** The folders that are on, with Camera on by default when the user never touched it (SPEC §7.18.2). */
        fun enabledFolders(settings: BackupSettings): List<BackupFolder> {
            val camera = DeviceFolder(relativePath = DeviceFolder.CAMERA + "/", name = CAMERA_NAME)
            val chosen = settings.folders.filter { it.enabled }
            return if (settings.folders.none { it.matches(camera) }) {
                chosen + BackupFolder.defaultFor(camera)
            } else {
                chosen
            }
        }

        private const val CAMERA_NAME = "Camera"
    }
}

/** What a pass does to one ledger row. */
sealed interface LedgerChange {
    /** Insert or replace the row (its [BackupLedgerItem.rowId] is 0 for a new one). */
    data class Upsert(val item: BackupLedgerItem) : LedgerChange

    data class Delete(val rowId: Long) : LedgerChange

    data object None : LedgerChange
}

/**
 * Turns what MediaStore says into ledger rows (SPEC §7.18.3), pure so it can be tested without a device:
 * - a new file in a backed-up folder is [BackupState.PENDING] (or [BackupState.SKIPPED] as "existing"), with the
 *   Files-compatible remote path of its folder (§7.18.2);
 * - a file that changed on the device starts again unless it is on the server;
 * - a file that is gone (deleted, moved out of the folders, no longer visible with partial access) loses its row
 *   unless it is on the server, which keeps its row (not [BackupLedgerItem.present]) for duplicate protection.
 */
class LedgerPlanner(private val scope: LedgerScope) {

    /** Whether the EXIF `DateTime` of [media] has to be read for its remote path (date subfolders, JPEG or TIFF). */
    fun needsExif(media: DeviceMedia, known: BackupLedgerItem?): Boolean {
        val folder = scope.folderOf(media.volume, media.relativePath, media.video)
        val dated = folder != null && folder.dateSubfolders != DateSubfolders.NONE &&
            AutoUploadCaptureTime.readsExif(media.displayName)
        return when {
            !dated -> false
            known == null -> true
            known.state.isOnServer -> false
            else -> known.exifDateTime == null || known.contentChanged(media)
        }
    }

    /**
     * A file as MediaStore lists it now.
     *
     * @param known its row: the same MediaStore id, or a row on the server that is the same file under an older id
     * @param exifDateTime the EXIF `DateTime` read for it ("" when it has none), when [needsExif]
     */
    fun found(media: DeviceMedia, known: BackupLedgerItem?, exifDateTime: String?, now: Long): LedgerChange {
        val folder = scope.folderOf(media.volume, media.relativePath, media.video)
            ?: return known?.let { gone(it, now) } ?: LedgerChange.None
        if (known == null) {
            val item = BackupLedgerItem(
                mediaStoreId = media.id,
                volume = media.volume,
                relativePath = media.relativePath,
                displayName = media.displayName,
                mimeType = media.mimeType,
                video = media.video,
                size = media.size,
                dateTaken = media.dateTaken,
                dateModified = media.dateModified,
                dateAdded = media.dateAdded,
                generationAdded = media.generationAdded,
                generationModified = media.generationModified,
                folder = folder.relativePath,
                exifDateTime = exifDateTime,
                state = BackupState.PENDING,
                remotePath = null,
                firstSeen = now,
                updatedAt = now,
            )
            return LedgerChange.Upsert(assign(item, folder))
        }
        val changed = known.contentChanged(media)
        val refreshed = known.copy(
            mediaStoreId = media.id,
            volume = media.volume,
            relativePath = media.relativePath,
            displayName = media.displayName,
            mimeType = media.mimeType,
            video = media.video,
            size = media.size,
            dateTaken = media.dateTaken,
            dateModified = media.dateModified,
            dateAdded = media.dateAdded,
            generationAdded = media.generationAdded,
            generationModified = media.generationModified,
            exifDateTime = exifDateTime ?: known.exifDateTime.takeUnless { changed },
            contentHash = known.contentHash.takeUnless { changed },
            present = true,
        )
        val item = when {
            // On the server: where it is stays as it is; the folder is where the file is now.
            known.state.isOnServer -> refreshed.copy(folder = folder.relativePath)

            changed -> assign(
                refreshed.copy(
                    state = BackupStateMachine.onDeviceChange(known.state),
                    attempts = 0,
                    lastError = null,
                ),
                folder,
            )

            else -> assign(refreshed, folder)
        }
        return if (item == known) LedgerChange.None else LedgerChange.Upsert(item.copy(updatedAt = now))
    }

    /** A file that is no longer in a backed-up folder on the device, or no longer visible to the app. */
    fun gone(known: BackupLedgerItem, now: Long): LedgerChange = when {
        !known.state.isOnServer -> LedgerChange.Delete(known.rowId)
        known.present -> LedgerChange.Upsert(known.copy(present = false, updatedAt = now))
        else -> LedgerChange.None
    }

    /** A row MediaStore did not report as changed, assigned again after other choices ([ScanMode.FULL]). */
    fun reassign(known: BackupLedgerItem, now: Long): LedgerChange {
        if (!known.present || known.state.isOnServer) return LedgerChange.None
        val folder = scope.folderOf(known.volume, known.relativePath, known.video) ?: return gone(known, now)
        val item = assign(known, folder)
        return if (item == known) LedgerChange.None else LedgerChange.Upsert(item.copy(updatedAt = now))
    }

    /** Folder, remote path and "existing" of a row that is not on the server. */
    private fun assign(item: BackupLedgerItem, folder: BackupFolder): BackupLedgerItem {
        val since = scope.folderSince[LedgerScope.FolderKey.of(folder)]
        val existing = !scope.uploadExisting && since != null && item.dateAdded <= since
        val state = when {
            existing && item.state == BackupState.PENDING -> BackupState.SKIPPED
            !existing && item.state == BackupState.SKIPPED -> BackupState.PENDING
            else -> item.state
        }
        return item.copy(
            folder = folder.relativePath,
            state = state,
            skipReason = if (state == BackupState.SKIPPED) BackupSkipReason.EXISTING else null,
            remotePath = remotePath(item, folder),
        )
    }

    /** The Files-compatible remote path of a file of [folder] (SPEC §7.18.2). */
    fun remotePath(item: BackupLedgerItem, folder: BackupFolder): String = AutoUploadPaths.remotePath(
        folder = folder,
        fileRelativePath = item.relativePath,
        fileName = item.displayName,
        captureTime = AutoUploadCaptureTime.of(
            fileName = item.displayName,
            exifDateTime = item.exifDateTime,
            lastModified = item.dateModified * MILLIS_PER_SECOND,
            zone = scope.zone,
            locale = scope.locale,
        ),
        rules = scope.rules,
        serverMajorVersion = scope.serverMajorVersion,
        locale = scope.locale,
        zone = scope.zone,
    )

    private fun BackupLedgerItem.contentChanged(media: DeviceMedia) =
        ScanCursor.contentChanged(media.size, media.dateModified, size, dateModified)

    private companion object {
        const val MILLIS_PER_SECOND = 1000L
    }
}
