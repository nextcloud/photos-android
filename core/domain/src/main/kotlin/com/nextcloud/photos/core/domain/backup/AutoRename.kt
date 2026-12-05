/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.FilenameRules

/**
 * Port of the Files app's `AutoRename` (nextcloud/android `com.nextcloud.utils.autoRename.AutoRename`), which it
 * applies to every auto upload path: characters and extensions the server forbids become "_", the file extension is
 * lowercased, and invisible characters are removed. Kept step by step as Files does it, so both apps arrive at the
 * same remote path (SPEC §7.18.2).
 */
object AutoRename {
    private const val SEPARATOR = "/"
    private const val REPLACEMENT = "_"
    private const val SPACE = " "
    private const val DOT = "."

    /** Nextcloud 30 introduced the rules; from 32 on they apply only with `windows_compatible_filenames`. */
    private const val FIRST_VERSION = 30
    private const val SWITCHABLE_VERSION = 32

    private val nonPrintable = Regex("""\p{C}""")

    /**
     * @param path a file path ("/InstantUpload/Camera/IMG.JPG") or, ending with "/", a folder path
     * @param serverMajorVersion null when unknown: the rules are not applied, as Files with no capability
     * @param isFolderPath null decides by the trailing "/"
     */
    fun rename(path: String, rules: FilenameRules, serverMajorVersion: Int?, isFolderPath: Boolean? = null): String {
        if (!applies(rules, serverMajorVersion)) return path

        val isFolder = isFolderPath ?: path.endsWith(SEPARATOR)
        var segments = path.split(SEPARATOR)

        val characters = if (isFolder) {
            rules.forbiddenCharacters.filter {
                it != SEPARATOR
            }
        } else {
            rules.forbiddenCharacters
        }
        segments = segments.map { segment ->
            characters.fold(segment) { current, forbidden -> current.replace(forbidden, REPLACEMENT) }
        }

        val extensions = rules.forbiddenExtensions
        if (SPACE in extensions) segments = segments.map { it.trim() }
        if (DOT in extensions) segments = segments.map { replaceDots(it) }
        extensions.filter { it != SPACE && it != DOT }.forEach { forbidden ->
            segments = segments.map { replaceExtension(forbidden, it) }
        }

        val joined = segments.joinToString(SEPARATOR)
        val renamed = if (isFolder) joined else lowercaseExtension(joined)
        val cleaned = if (removesInvisibleCharacters(rules)) renamed.replace(nonPrintable, "") else renamed
        return cleaned.trim()
    }

    /** Files' `OCCapability.checkWCFRestrictions`. */
    fun applies(rules: FilenameRules, serverMajorVersion: Int?): Boolean = when {
        serverMajorVersion == null -> false
        serverMajorVersion >= SWITCHABLE_VERSION -> rules.windowsCompatible
        else -> serverMajorVersion >= FIRST_VERSION
    }

    private fun removesInvisibleCharacters(rules: FilenameRules) = rules.forbiddenNames.isNotEmpty() ||
        rules.forbiddenCharacters.isNotEmpty() ||
        rules.forbiddenExtensions.isNotEmpty() ||
        rules.forbiddenBaseNames.isNotEmpty()

    private fun replaceDots(segment: String): String =
        if (startsOrEnds(DOT, segment)) segment.replaceFirst(DOT, REPLACEMENT) else segment

    private fun replaceExtension(forbidden: String, segment: String): String = if (startsOrEnds(forbidden, segment)) {
        val replacement = forbidden.replace(DOT, REPLACEMENT, ignoreCase = true).lowercase()
        segment.replace(forbidden, replacement, ignoreCase = true)
    } else {
        segment
    }

    private fun startsOrEnds(forbidden: String, segment: String) =
        segment.endsWith(forbidden, ignoreCase = true) || segment.startsWith(forbidden, ignoreCase = true)

    /** commons-io `FilenameUtils.getExtension`/`removeExtension` on the whole path, as Files calls them. */
    private fun lowercaseExtension(path: String): String {
        val dot = path.lastIndexOf(DOT)
        if (dot < 0 || path.lastIndexOf(SEPARATOR) > dot) return path
        val extension = path.substring(dot + 1).lowercase()
        val withoutExtension = path.substring(0, dot)
        return if (extension.isNotEmpty()) "$withoutExtension.$extension" else withoutExtension
    }
}
