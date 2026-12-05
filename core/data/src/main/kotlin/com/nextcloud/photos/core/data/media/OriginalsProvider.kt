/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.media

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MediaItem
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking
import java.io.FileNotFoundException

/** The content URIs of originals that other apps can read, for drag and drop out of the app (SPEC §6.6). */
object OriginalUris {
    private const val AUTHORITY_SUFFIX = ".originals"
    private const val SEGMENTS = 2

    /**
     * In the `ClipDescription` extras of a drag out of this app: the account of its photos. A drop target of this app
     * tells its own photos by it before the drop (SPEC §7.24: dropped onto an album they are added, not uploaded).
     */
    const val EXTRA_ACCOUNT = "com.nextcloud.photos.extra.ACCOUNT"

    /** A file of an account: content://<package>.originals/<account>/<fileId>. */
    data class Ref(val account: AccountId, val fileId: Long)

    fun authority(context: Context): String = context.packageName + AUTHORITY_SUFFIX

    fun of(context: Context, account: AccountId, fileId: Long): Uri = Uri.Builder()
        .scheme("content")
        .authority(authority(context))
        .appendPath(account.value)
        .appendPath(fileId.toString())
        .build()

    /** The account and file of [uri], or null when it is not one of ours. */
    fun parse(context: Context, uri: Uri): Ref? {
        if (uri.scheme != "content" || uri.authority != authority(context)) return null
        val segments = uri.pathSegments
        if (segments.size != SEGMENTS) return null
        val fileId = segments[1].toLongOrNull() ?: return null
        return Ref(AccountId(segments[0]), fileId)
    }
}

/**
 * Serves the originals behind [OriginalUris] (SPEC §6.6: `ClipData` with content URIs, originals downloaded lazily):
 * name and size for `query`, the MIME type, and the file itself, downloaded into the account's cache when a receiving
 * app opens it. Not exported; apps get read access to the URIs of a drag (`DRAG_FLAG_GLOBAL_URI_READ`).
 */
class OriginalsProvider : ContentProvider() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun accounts(): AccountRepository

        fun library(): LibraryRepository

        fun originals(): Originals
    }

    private val dependencies: Dependencies by lazy {
        EntryPointAccessors.fromApplication(requireNotNull(context).applicationContext, Dependencies::class.java)
    }

    override fun onCreate(): Boolean = true

    private fun resolve(uri: Uri): Pair<Account, MediaItem>? {
        val ref = OriginalUris.parse(requireNotNull(context), uri) ?: return null
        return runBlocking {
            val account = dependencies.accounts().get(ref.account) ?: return@runBlocking null
            val item = dependencies.library().items(ref.account, listOf(ref.fileId)).firstOrNull()
                ?: return@runBlocking null
            account to item
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val (_, item) = resolve(uri) ?: return null
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val values = columns.map { column ->
            when (column) {
                OpenableColumns.DISPLAY_NAME -> item.name
                OpenableColumns.SIZE -> item.size
                else -> null
            }
        }
        return MatrixCursor(columns, 1).apply { addRow(values) }
    }

    override fun getType(uri: Uri): String? = resolve(uri)?.second?.mimeType

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Originals are read-only")
        val (account, item) = resolve(uri) ?: throw FileNotFoundException("No such photo")
        val file = runCatching { runBlocking { dependencies.originals().get(account, item) } }
            .getOrElse {
                PhotosLog.w(TAG, "Original for a drag could not be downloaded", it)
                throw FileNotFoundException("The original could not be downloaded")
            }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        0

    private companion object {
        const val TAG = "OriginalsProvider"
    }
}
