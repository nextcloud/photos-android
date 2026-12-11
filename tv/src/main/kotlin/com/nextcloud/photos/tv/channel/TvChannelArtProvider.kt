/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.channel

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Serves the channel's covers to the launcher (SPEC §9), read-only: only files of the channel's folder with names the
 * channel makes ([TvChannelPlan.isValidCoverName]); nothing else of the app can be read through it.
 */
class TvChannelArtProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read-only")
        val name = uri.lastPathSegment?.takeIf { uri.pathSegments.size == 1 && TvChannelPlan.isValidCoverName(it) }
            ?: throw FileNotFoundException(uri.toString())
        // The file is looked up among the channel's own files, never made from the request's path.
        val file = File(requireNotNull(context).filesDir, FOLDER).listFiles()
            ?.firstOrNull { it.isFile && it.name == name }
            ?: throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "image/jpeg"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        0

    companion object {
        private const val FOLDER = "channel"

        fun uri(context: Context, name: String): Uri = Uri.parse("content://${context.packageName}.channelart/$name")
    }
}
