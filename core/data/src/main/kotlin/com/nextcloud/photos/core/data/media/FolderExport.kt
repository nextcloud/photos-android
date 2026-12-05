/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.media

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.nextcloud.photos.core.model.MediaItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject

/**
 * "Export to folder" (SPEC §7.3, §7.24; iOS exports to Files as well as to the Photos library): copies the original,
 * unchanged, into a folder the user picked with the system folder picker (`ACTION_OPEN_DOCUMENT_TREE`). The folder's
 * provider makes the name unique when a file of that name is there.
 */
class FolderExport @Inject constructor(@param:ApplicationContext private val context: Context) {

    suspend fun save(tree: Uri, item: MediaItem, original: File): Uri = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val created = DocumentsContract.createDocument(resolver, folder, item.mimeType, item.name)
            ?: throw IOException("The folder refused the file")
        try {
            resolver.openOutputStream(created)?.use { output -> original.inputStream().use { it.copyTo(output) } }
                ?: throw IOException("Cannot write to the folder")
        } catch (e: IOException) {
            runCatching { DocumentsContract.deleteDocument(resolver, created) }
            throw e
        }
        created
    }
}
