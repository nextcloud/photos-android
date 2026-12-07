/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

/**
 * The Files app's names for an upload whose name is taken (`NameCollisionPolicy.RENAME`,
 * `UploadFileChecker.findAvailableRemotePath`): " (2)" to " (100)" before the extension, "IMG_1 (2).jpg". Backup uses
 * the same rule (SPEC §7.18.4), so both apps give a second file the same name, and each one recognises the other's
 * copies.
 */
object FilesNameCollision {
    const val FIRST_COPY = 2
    const val LAST_COPY = 100
    private const val SEPARATOR = '/'
    private const val EXTENSION_SEPARATOR = '.'

    /** [path] with the copy number [number]: "/a/IMG_1.jpg" → "/a/IMG_1 (2).jpg"; without extension at the end. */
    fun copyPath(path: String, number: Int): String {
        val extensionStart = extensionStart(path)
        return path.substring(0, extensionStart) + " ($number)" + path.substring(extensionStart)
    }

    /** The names the Files app tries after [path], in its order. */
    fun copyPaths(path: String): Sequence<String> = (FIRST_COPY..LAST_COPY).asSequence().map { copyPath(path, it) }

    /** Whether [name] is a copy the Files app names after [original] ("IMG_1 (7).jpg" for "IMG_1.jpg"). */
    fun isCopyOf(name: String, original: String): Boolean {
        val base = original.substring(0, extensionStart(original))
        val extension = original.substring(base.length)
        if (!name.startsWith("$base (") || !name.endsWith(")$extension")) return false
        val number = name.substring(base.length + 2, name.length - extension.length - 1)
        return number.all(Char::isDigit) && number.toIntOrNull() in FIRST_COPY..LAST_COPY && !number.startsWith("0")
    }

    /** Where the extension of the last path segment starts (its dot), or the end when it has none. */
    private fun extensionStart(path: String): Int {
        val nameStart = path.lastIndexOf(SEPARATOR) + 1
        return path.lastIndexOf(EXTENSION_SEPARATOR).takeIf { it > nameStart } ?: path.length
    }

    /** [path] if it is free, else the first free copy name, null when all are taken (the Files app gives up too). */
    fun availablePath(path: String, taken: (String) -> Boolean): String? =
        (sequenceOf(path) + copyPaths(path)).firstOrNull { !taken(it) }
}
