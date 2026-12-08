/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * A collaborative system tag (SPEC §7.10, TG-1…TG-3, as iOS §7.10). Tags are shared with Files and the web: a tag given
 * here shows there too.
 *
 * @param userAssignable false for restricted tags, such as the object and scene tags of the Recognize app: they are
 *   shown, but not offered in the tag picker
 * @param canAssign whether this user may give or take the tag (restricted tags: admins and the tag's groups)
 * @param color `#rrggbb`, where the server has tag colours
 * @param count on how many photos it is: the server's count of images, or the photos known here when the server has
 *   not counted it yet
 * @param cover a photo with the tag, for its card
 */
data class Tag(
    val id: Long,
    val name: String,
    val userVisible: Boolean = true,
    val userAssignable: Boolean = true,
    val canAssign: Boolean = true,
    val color: String? = null,
    val count: Int = 0,
    val cover: TagCover? = null,
) {
    /** Offered in the tag picker (as the web and iOS: visible and user-assignable tags). */
    val inPicker: Boolean get() = userVisible && userAssignable

    /** The user can give or take it. */
    val editable: Boolean get() = inPicker && canAssign
}

/** The photo on a tag's card; [etag] is empty while the photo is not known on the device. */
data class TagCover(val fileId: Long, val etag: String)

/** Whether a tag is on all, some or none of the photos the tag picker was opened for. */
enum class TagMark {
    ALL,
    SOME,
    NONE,
    ;

    /** Tapping a tag: on all photos it is taken off, otherwise it is given to all (as iOS `TagMark`). */
    val assignsOnTap: Boolean get() = this != ALL

    companion object {
        fun of(count: Int, total: Int): TagMark = when {
            count <= 0 -> NONE
            count >= total -> ALL
            else -> SOME
        }
    }
}

/** Tag names and which photos can carry tags (SPEC §7.10). */
object Tags {
    /** The name a new tag gets: without surrounding spaces; null when nothing is left. */
    fun name(text: String): String? = text.trim().ifEmpty { null }

    /**
     * The server lets a user tag only files they may change (`oc:permissions` with `W`); others' read-only shares
     * and photos of albums shared with the user cannot be tagged.
     */
    fun canTag(item: MediaItem): Boolean = item.isInOwnFiles && item.permissions?.contains(UPDATE) == true

    /** The tags whose names contain [filter] (any case), all of them for an empty filter. */
    fun filter(tags: List<Tag>, filter: String): List<Tag> {
        val text = filter.trim()
        return if (text.isEmpty()) tags else tags.filter { it.name.contains(text, ignoreCase = true) }
    }

    /** A tag of that name (any case) among [tags]: creating it again would fail, so it is used instead. */
    fun named(tags: List<Tag>, name: String): Tag? = tags.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    private const val UPDATE = 'W'
}
