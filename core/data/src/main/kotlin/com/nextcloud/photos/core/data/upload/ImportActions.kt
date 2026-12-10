/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.network.FileOperations
import com.nextcloud.photos.core.network.NetworkException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import javax.inject.Inject

/**
 * What a library import does with a file once it is on the server (SPEC §7.18.9, as iOS `LibraryImporter`): the
 * export's favourite, its caption as a comment (Nextcloud has no caption field of its own), the position where the
 * file has none and none could be written into it (a PROPPATCH on Nextcloud 35+), and the albums it goes into (ids in
 * the account's library database).
 */
@Serializable
data class ImportActions(
    val favorite: Boolean = false,
    val caption: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val albumIds: List<Long> = emptyList(),
) {
    val isEmpty: Boolean get() = !favorite && caption == null && latitude == null && albumIds.isEmpty()

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(text: String?): ImportActions? = text?.let {
            try {
                json.decodeFromString(serializer(), it)
            } catch (_: SerializationException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}

/** The albums of an import: the user's own album of a name (created when there is none) and adding files to it. */
interface ImportAlbums : UploadAlbums {
    suspend fun ownAlbumNamed(account: AccountId, name: String): Long
}

/** Runs a file's [ImportActions] after its upload. */
fun interface UploadImportActions {
    suspend fun afterUpload(account: AccountId, actions: ImportActions, file: UploadedMedia)
}

/** [UploadImportActions] against the account's server; each action on its own, a failure is logged and left. */
class ServerImportActions @Inject constructor(
    private val accounts: AccountRepository,
    private val credentials: AccountCredentialsProvider,
    private val files: FileOperations,
    private val albums: UploadAlbums,
    private val features: ServerFeaturesRepository,
) : UploadImportActions {
    override suspend fun afterUpload(account: AccountId, actions: ImportActions, file: UploadedMedia) {
        val current = accounts.get(account) ?: return
        val client = runCatching { credentials.credentials(current) }.getOrNull() ?: return
        if (actions.favorite) attempt("favourite") { files.setFavorite(client, file.path, true) }
        actions.caption?.let { caption -> attempt("comment") { files.comment(client, file.fileId, caption) } }
        val latitude = actions.latitude
        val longitude = actions.longitude
        if (latitude != null && longitude != null && features.observeCurrent(current)?.metadataEdit == true) {
            attempt("position") { files.setMetadata(client, file.path, null, latitude, longitude, false) }
        }
        actions.albumIds.forEach { album -> albums.addUploaded(account, album, file) }
    }

    private suspend fun attempt(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: NetworkException) {
            PhotosLog.w(TAG, "Import: the $what of an uploaded file failed", e)
        }
    }

    private companion object {
        const val TAG = "ImportActions"
    }
}
