/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import android.net.Uri
import com.nextcloud.common.NextcloudClient
import com.nextcloud.common.OkHttpMethodBase
import com.nextcloud.photos.core.network.features.DavMethod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.FormBody
import okhttp3.Request
import java.net.HttpURLConnection
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The Photos app's user settings that the web app shares (TL-7, iOS §7.25 "synced with the web app"), and the folder
 * listing for choosing timeline folders. Moves to android-library with the Photos API work (SPEC §15.1).
 */
@Singleton
class PhotosConfigService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) {
    /** Writes `photosSourceFolders` (JSON array of paths below the user's files root). */
    suspend fun setSourceFolders(credentials: ClientCredentials, folders: List<String>) =
        setConfig(credentials, SOURCE_FOLDERS, JsonArray(folders.map { JsonPrimitive(it) }).toString())

    /** Writes `photosLocation`, the upload folder. */
    suspend fun setUploadFolder(credentials: ClientCredentials, folder: String) =
        setConfig(credentials, UPLOAD_FOLDER, folder)

    /** Writes `albumsSortOrder` or `albumPhotosSortOrder` (AL-1, AL-2), on servers that have them. */
    suspend fun setAlbumSortOrder(credentials: ClientCredentials, photos: Boolean, value: String) =
        setConfig(credentials, if (photos) ALBUM_PHOTOS_SORT_ORDER else ALBUMS_SORT_ORDER, value)

    /** Writes `onThisDayNotifications` (the server's daily On this day notification, ME-1), on servers that have it. */
    suspend fun setOnThisDayNotifications(credentials: ClientCredentials, enabled: Boolean) =
        setConfig(credentials, ON_THIS_DAY_NOTIFICATIONS, enabled.toString())

    private suspend fun setConfig(credentials: ClientCredentials, key: String, value: String) = certificates.retrying {
        withContext(Dispatchers.IO) {
            val client = clients.nextcloudClient(credentials)
            val method = PutForm("${client.baseUri}/index.php/apps/photos/api/v1/config/$key", mapOf("value" to value))
            val status = execute(client, method).first
            if (status != HttpURLConnection.HTTP_OK) {
                throw NetworkException(NetworkFailure.OTHER, "config $key: HTTP $status", httpStatus = status)
            }
        }
    }

    /** Subfolders of [path] ("/" is the user's files root), sorted by name; for the folder picker. */
    suspend fun listFolders(credentials: ClientCredentials, path: String): List<String> = certificates.retrying {
        withContext(Dispatchers.IO) {
            val client = clients.nextcloudClient(credentials)
            val root = "${credentials.serverUrl}/remote.php/dav/files/${Uri.encode(credentials.userId)}"
            val url = root + path.trimEnd('/').split('/').joinToString("/") { Uri.encode(it) } + "/"
            val (status, body) = execute(client, DavMethod.propfind(url, depth = 1))
            if (status != DavMethod.MULTI_STATUS) {
                throw NetworkException(NetworkFailure.OTHER, "list folders: HTTP $status", httpStatus = status)
            }
            DavListing.folders(body, rootPath = Uri.parse(root).path.orEmpty(), parent = path)
        }
    }

    private fun execute(client: NextcloudClient, method: OkHttpMethodBase): Pair<Int, String> = try {
        val status = client.execute(method)
        status to method.getResponseBodyAsString()
    } finally {
        method.releaseConnection()
    }

    /** A form PUT, as the web app sends it; the OCS-APIRequest header lets app passwords pass the CSRF check. */
    private class PutForm(uri: String, private val form: Map<String, String>) : OkHttpMethodBase(uri, true) {
        override fun applyType(temp: Request.Builder) {
            temp.put(FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build())
        }
    }

    private companion object {
        const val SOURCE_FOLDERS = "photosSourceFolders"
        const val UPLOAD_FOLDER = "photosLocation"
        const val ALBUMS_SORT_ORDER = "albumsSortOrder"
        const val ALBUM_PHOTOS_SORT_ORDER = "albumPhotosSortOrder"
        const val ON_THIS_DAY_NOTIFICATIONS = "onThisDayNotifications"
    }
}

/** Parses a PROPFIND Depth 1 answer into the paths of the child folders (pure, unit-tested). */
object DavListing {
    private val response = Regex("""<d:response>(.*?)</d:response>""", RegexOption.DOT_MATCHES_ALL)
    private val href = Regex("""<d:href>([^<]+)</d:href>""")

    /**
     * @param rootPath URL path of the user's files root, for example "/remote.php/dav/files/alice"
     * @param parent the listed folder, below the files root
     */
    fun folders(xml: String, rootPath: String, parent: String): List<String> = response.findAll(xml)
        .map { it.groupValues[1] }
        .filter { "<d:collection" in it }
        .mapNotNull { href.find(it)?.groupValues?.get(1) }
        .map { Uri.decode(it).removePrefix(rootPath).trimEnd('/').ifEmpty { "/" } }
        .filter { it != parent.trimEnd('/').ifEmpty { "/" } && !it.substringAfterLast('/').startsWith(".") }
        .sortedBy { it.lowercase() }
        .toList()
}
