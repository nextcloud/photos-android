/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/** Where a manual upload is (SPEC §7.17). */
enum class UploadState {
    /** Waiting for its turn, a connection or a retry. */
    QUEUED,

    /** Being uploaded now. */
    RUNNING,

    /** On the server. */
    DONE,

    /** Failed for good; "Try again" queues it again. */
    FAILED,

    /** Cancelled by the user. */
    CANCELLED,
    ;

    val finished: Boolean get() = this == DONE || this == FAILED || this == CANCELLED
}

/** Why an upload failed for good. */
enum class UploadError {
    /** The file on this device cannot be read any more (deleted, or the permission was taken back). */
    SOURCE_UNREADABLE,

    /** The server rejected the login. */
    UNAUTHORIZED,

    /** Not enough space on the server (507). */
    QUOTA,

    /** The server does not allow this file or folder (403, forbidden name, too large). */
    REJECTED,

    /** Anything else after all retries. */
    OTHER,
}

/**
 * One file of a manual upload, as the transfers view shows it.
 *
 * @param folder the target folder below the user's files root, for example "/Photos"
 * @param remotePath where it went (or goes), with the name the conflict handling chose; null before it started
 */
data class Upload(
    val id: Long,
    val accountId: AccountId,
    val name: String,
    val mimeType: String,
    val size: Long,
    val uploadedBytes: Long,
    val state: UploadState,
    val folder: String,
    val remotePath: String?,
    val error: UploadError?,
    val createdAt: Long,
) {
    val isVideo: Boolean get() = mimeType.startsWith("video/")

    /** 0…1, or null while the size is unknown. */
    val progress: Float? get() = if (size > 0) (uploadedBytes.toFloat() / size).coerceIn(0f, 1f) else null
}

/** Summary for the toolbar indicator and the notification (SPEC §7.17, as iOS TransfersIndicatorState). */
data class UploadSummary(
    val active: Int = 0,
    val failed: Int = 0,
    val done: Int = 0,
    val totalBytes: Long = 0,
    val uploadedBytes: Long = 0,
) {
    /** The indicator shows only while uploads run or when some failed. */
    val visible: Boolean get() = active > 0 || failed > 0

    val progress: Float? get() = if (totalBytes > 0) (uploadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null

    companion object {
        fun of(uploads: List<Upload>): UploadSummary {
            val active = uploads.filter { !it.state.finished }
            return UploadSummary(
                active = active.size,
                failed = uploads.count { it.state == UploadState.FAILED },
                done = uploads.count { it.state == UploadState.DONE },
                totalBytes = active.sumOf { it.size.coerceAtLeast(0) },
                uploadedBytes = active.sumOf { it.uploadedBytes },
            )
        }
    }
}
