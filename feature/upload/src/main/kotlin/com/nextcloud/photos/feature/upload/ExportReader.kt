/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import com.nextcloud.photos.core.data.upload.DocumentSource
import com.nextcloud.photos.core.domain.libraryimport.ExportFiles
import com.nextcloud.photos.core.domain.libraryimport.ExportPick
import com.nextcloud.photos.core.logging.PhotosLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale
import javax.inject.Inject

/** Opens the exports the user picked (SPEC §7.18.9). */
fun interface ExportSource {
    /** [documents] (ZIP parts or single files) and [trees] (unpacked exports, folders of parts), [onCount] as found. */
    suspend fun open(documents: List<String>, trees: List<String>, onCount: (Int) -> Unit): ExportFiles
}

/**
 * Exports picked with the system's file picker (as iOS's one picker for everything): ZIP parts are read in place
 * through their file descriptors (never unpacked as a whole), folders are walked with the documents provider. Access
 * is persisted, so the queued files upload from where they are, also after a restart.
 */
class DocumentExportSource @Inject constructor(@param:ApplicationContext private val context: Context) : ExportSource {
    private val resolver get() = context.contentResolver

    override suspend fun open(documents: List<String>, trees: List<String>, onCount: (Int) -> Unit): ExportFiles =
        withContext(Dispatchers.IO) {
            val picks = mutableListOf<ExportPick>()
            var count = 0
            try {
                for (document in documents) {
                    val uri = Uri.parse(document)
                    persist(uri)
                    val (name, size) = describe(uri)
                    picks += if (name.lowercase(Locale.ROOT).endsWith(ZIP)) {
                        ExportPick.Zip(DocumentSource(resolver, uri), document)
                    } else {
                        ExportPick.Single(name, size, document)
                    }
                    onCount(++count)
                }
                for (tree in trees) {
                    val uri = Uri.parse(tree)
                    persist(uri)
                    val root = DocumentsContract.getTreeDocumentId(uri)
                    val name = describe(DocumentsContract.buildDocumentUriUsingTree(uri, root)).first
                    val listed = mutableListOf<ExportPick.Listed>()
                    val folders = ArrayDeque(listOf(root to ""))
                    while (folders.isNotEmpty()) {
                        ensureActive()
                        val (id, path) = folders.removeFirst()
                        for (child in children(uri, id)) {
                            val childPath = if (path.isEmpty()) child.name else "$path/${child.name}"
                            when {
                                child.name.startsWith(".") -> Unit

                                child.mime == Document.MIME_TYPE_DIR -> folders += child.id to childPath

                                else -> {
                                    val location = DocumentsContract.buildDocumentUriUsingTree(uri, child.id)
                                    listed += ExportPick.Listed(childPath, child.size, location.toString())
                                    onCount(++count)
                                }
                            }
                        }
                    }
                    picks += ExportPick.Folder(name, listed) { DocumentSource(resolver, Uri.parse(it.location)) }
                }
                ExportFiles.open(picks, { location ->
                    resolver.openInputStream(Uri.parse(location)) ?: throw IOException("No content")
                }, File(context.cacheDir, SCRATCH))
            } catch (e: IOException) {
                picks.filterIsInstance<ExportPick.Zip>().forEach { runCatching { it.source.close() } }
                throw e
            }
        }

    private fun persist(uri: Uri) {
        runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            .onFailure { PhotosLog.w(TAG, "Access to an export is not kept", it) }
    }

    private fun describe(uri: Uri): Pair<String, Long> = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) {
                it.getString(0).orEmpty() to if (it.isNull(1)) 0L else it.getLong(1)
            } else {
                null
            }
        }
    }.getOrNull() ?: (uri.lastPathSegment.orEmpty() to 0L)

    private class Child(val id: String, val name: String, val mime: String?, val size: Long)

    private fun children(tree: Uri, parent: String): List<Child> {
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
        )
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        return runCatching {
            resolver.query(uri, columns, null, null, null)?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(
                            Child(
                                id = cursor.getString(0),
                                name = cursor.getString(1).orEmpty(),
                                mime = cursor.getString(2),
                                size = if (cursor.isNull(SIZE)) 0 else cursor.getLong(SIZE),
                            ),
                        )
                    }
                }
            }.orEmpty()
        }.onFailure { PhotosLog.w(TAG, "A folder of the export cannot be read", it) }.getOrDefault(emptyList())
    }

    private companion object {
        const val TAG = "ExportReader"
        const val ZIP = ".zip"
        const val SCRATCH = "import"
        const val SIZE = 3
    }
}
