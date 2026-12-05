/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import android.content.ClipData
import android.content.ClipDescription
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.nextcloud.photos.core.data.media.OriginalUris
import com.nextcloud.photos.core.model.AccountId

/**
 * What a drop brings (SPEC §6.6, §7.24).
 *
 * @param files photos and videos from other apps (content URIs), uploaded
 * @param own photos of this app's current account dragged out of a grid (another window): added to an album, never
 *   uploaded again
 */
data class Dropped(val files: List<String> = emptyList(), val own: List<Long> = emptyList()) {
    val isEmpty: Boolean get() = files.isEmpty() && own.isEmpty()
}

/** Reads drags and drops for the drop targets of the app: which drags to take, and what a drop brings. */
object DropIntake {
    private val MEDIA = arrayOf("image/*", "video/*")

    /** A drag out of this app's grid: its photos are already on the server. */
    fun isOwn(description: ClipDescription?): Boolean =
        description?.extras?.containsKey(OriginalUris.EXTRA_ACCOUNT) == true

    /**
     * Whether a target takes a drag that starts: photos and videos from other apps; this app's own photos only where
     * [ownAccepted] (an album adds them; the library has them already) and only from another window ([fromThisWindow]
     * is false: a drag inside the window is not a drop onto the album shown).
     */
    fun accepts(description: ClipDescription?, ownAccepted: Boolean, fromThisWindow: Boolean = false): Boolean = when {
        description == null -> false
        isOwn(description) -> ownAccepted && !fromThisWindow
        else -> MEDIA.any(description::hasMimeType)
    }

    /**
     * The photos and videos of a drop. Own photos of [account] are recognised by their URIs; anything that is not a
     * photo or video (by [typeOf], the provider's MIME type) is left out, and so are non-content URIs.
     */
    fun read(context: Context, clip: ClipData, account: AccountId?, typeOf: (Uri) -> String?): Dropped {
        val uris = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
            .filter { it.scheme == ContentResolver.SCHEME_CONTENT }
        val files = mutableListOf<String>()
        val own = mutableListOf<Long>()
        uris.forEach { uri ->
            val ref = OriginalUris.parse(context, uri)
            when {
                ref != null && ref.account == account -> own += ref.fileId
                isMedia(typeOf(uri) ?: clip.description.singleType()) -> files += uri.toString()
            }
        }
        return Dropped(files.distinct(), own.distinct())
    }

    private fun isMedia(mimeType: String?): Boolean =
        mimeType != null && (mimeType.startsWith("image/") || mimeType.startsWith("video/"))

    /** The drag's MIME type when it has one only (some providers do not answer getType for their URIs). */
    private fun ClipDescription.singleType(): String? = if (mimeTypeCount == 1) getMimeType(0) else null
}
