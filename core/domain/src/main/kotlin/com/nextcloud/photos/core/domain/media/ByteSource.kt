/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.media

/** Random access to the bytes of a file, for example through HTTP range requests (SPEC §5.4). */
interface ByteSource {
    /** Length of the file in bytes. */
    val size: Long

    /** Up to [length] bytes from [position]; fewer only at the end of the file. */
    suspend fun read(position: Long, length: Int): ByteArray
}

/** Big-endian unsigned integers of [byteCount] bytes from [index]. */
internal fun ByteArray.unsigned(index: Int, byteCount: Int): Long {
    var value = 0L
    for (i in index until index + byteCount) value = (value shl Byte.SIZE_BITS) or (this[i].toLong() and BYTE_MASK)
    return value
}

internal const val BYTE_MASK = 0xFFL
