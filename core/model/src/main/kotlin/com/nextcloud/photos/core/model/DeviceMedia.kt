/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/** Where a device photo of the timeline stands with its backup (SPEC §7.18.7: the badge of the tile). */
enum class DeviceBackup {
    /** Not on the server yet (waiting, or not looked for yet). */
    NOT_BACKED_UP,

    /** Its upload is running. */
    UPLOADING,

    /** The last upload failed; "Back up now" tries it again. */
    FAILED,
}

/**
 * Ids of device photos in the timeline (SPEC §7.18.7, as iOS `DeviceMediaID`): a device photo has no server file id,
 * so it gets a negative id made of its MediaStore `_ID`. Server ids are positive and the grid's headers use small
 * negative ids (-1, -2, …), so the three never meet; the id is the same in every launch, and the grid, the selection
 * and the keyboard cursor work with it unchanged.
 */
object DeviceMediaIds {
    /** Below every header id: a timeline has far fewer than 2³² sections. */
    private const val BASE = -(1L shl 32)

    fun of(mediaStoreId: Long): Long = BASE - mediaStoreId

    fun isDevice(id: Long): Boolean = id <= BASE

    /** The MediaStore `_ID` of a device photo's id, or null for a server file id. */
    fun mediaStoreId(id: Long): Long? = if (isDevice(id)) BASE - id else null
}
