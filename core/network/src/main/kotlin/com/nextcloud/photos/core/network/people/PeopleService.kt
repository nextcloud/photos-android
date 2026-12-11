/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.people

import com.nextcloud.android.lib.resources.recognize.CreateRecognizePersonRemoteOperation
import com.nextcloud.android.lib.resources.recognize.DeleteRecognizePersonRemoteOperation
import com.nextcloud.android.lib.resources.recognize.GetRecognizeApiKeyRemoteOperation
import com.nextcloud.android.lib.resources.recognize.GetRecognizeFacePhotosRemoteOperation
import com.nextcloud.android.lib.resources.recognize.GetRecognizePeopleRemoteOperation
import com.nextcloud.android.lib.resources.recognize.MoveRecognizeFaceRemoteOperation
import com.nextcloud.android.lib.resources.recognize.ReadFileFaceDetectionsRemoteOperation
import com.nextcloud.android.lib.resources.recognize.RecognizeFaceBox
import com.nextcloud.android.lib.resources.recognize.RecognizeFacePhoto
import com.nextcloud.android.lib.resources.recognize.RecognizePerson
import com.nextcloud.android.lib.resources.recognize.RemoveFaceFromRecognizePersonRemoteOperation
import com.nextcloud.android.lib.resources.recognize.RenameRecognizePersonRemoteOperation
import com.nextcloud.common.NextcloudClient
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.FaceBox
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.index.RemotePhoto
import com.nextcloud.photos.core.network.index.toRemotePhoto
import com.nextcloud.photos.core.network.toFailure
import com.nextcloud.photos.core.network.toNetworkException
import com.owncloud.android.lib.common.operations.RemoteOperationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** A person as Recognize lists it (SPEC §7.9). */
data class RemotePerson(
    /** The cluster id; null only when the server sends no cover (then a numeric [name] is the id). */
    val id: Long?,
    val name: String,
    val count: Int,
    val coverFileId: Long? = null,
    val coverBox: FaceBox? = null,
)

/** One face of a person (or of nobody): the photo, which face, and where it is (PE-5: `<detectionId>-<filename>`). */
data class RemoteFace(val detectionId: Long, val childName: String, val photo: RemotePhoto, val box: FaceBox? = null)

/**
 * A face Recognize found in a photo (`nc:face-detections`): whose ([clusterId] null for nobody; [title] the name, or
 * the cluster id while unnamed) and where.
 */
data class RemoteDetection(val clusterId: Long?, val title: String?, val box: FaceBox)

/**
 * The Recognize app's people (SPEC §7.9 PE-1…PE-5, as iOS `PhotosAPI` Recognize part; photos-apple
 * `photos-server-api.md` §13). Every call gets the Recognize API key first (PE-1) and keeps it for 20 hours; a refused
 * key is fetched once more. When the server gives none that works, calls fail with a [NetworkException] with HTTP
 * status 403 ([isNoAccess]).
 */
interface PeopleService {
    suspend fun people(credentials: ClientCredentials): List<RemotePerson>

    /** The faces of the person [name], or the unassigned faces for null; one per face. 404 for an unknown person. */
    suspend fun faces(credentials: ClientCredentials, name: String?): List<RemoteFace>

    /** 412 when another person has [newName]. */
    suspend fun rename(credentials: ClientCredentials, name: String, newName: String)

    /** A person without faces, to move faces to; 405 when the name is taken. */
    suspend fun create(credentials: ClientCredentials, name: String)

    suspend fun delete(credentials: ClientCredentials, name: String)

    /** "Not this person"; a face that is not the person's any more counts as done. */
    suspend fun removeFace(credentials: ClientCredentials, name: String, childName: String)

    /** Gives the face to the (existing) person [to]; from [from], or from the unassigned faces for null. */
    suspend fun moveFace(credentials: ClientCredentials, childName: String, from: String?, to: String)

    /** The faces in the user's file [path] (the info pane, as iOS `faceDetections`); needs no API key. */
    suspend fun detections(credentials: ClientCredentials, path: String): List<RemoteDetection>
}

/** The server gives no Recognize API key that works ("doesn't allow apps to access people yet", PE-1). */
val NetworkException.isNoAccess: Boolean get() = httpStatus == HTTP_FORBIDDEN

private const val HTTP_FORBIDDEN = 403

/** [PeopleService] with android-library's Recognize operations (android-library#2240), also for SSO accounts. */
@Singleton
class LibraryPeopleService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
    private val clock: Clock,
) : PeopleService {
    private class Key(val value: String?, val fetchedAt: Long)

    private val keys = ConcurrentHashMap<String, Key>()

    override suspend fun people(credentials: ClientCredentials): List<RemotePerson> =
        call(credentials) { client, key -> GetRecognizePeopleRemoteOperation(key).execute(client) }
            .orEmpty()
            .map { it.toRemote() }

    override suspend fun faces(credentials: ClientCredentials, name: String?): List<RemoteFace> =
        call(credentials) { client, key -> GetRecognizeFacePhotosRemoteOperation(name, key).execute(client) }
            .orEmpty()
            .map { it.toRemote() }

    override suspend fun rename(credentials: ClientCredentials, name: String, newName: String) {
        call(credentials) { client, key -> RenameRecognizePersonRemoteOperation(name, newName, key).execute(client) }
    }

    override suspend fun create(credentials: ClientCredentials, name: String) {
        call(credentials) { client, key -> CreateRecognizePersonRemoteOperation(name, key).execute(client) }
    }

    override suspend fun delete(credentials: ClientCredentials, name: String) {
        call(credentials, done = setOf(HTTP_NOT_FOUND)) { client, key ->
            DeleteRecognizePersonRemoteOperation(name, key).execute(client)
        }
    }

    override suspend fun removeFace(credentials: ClientCredentials, name: String, childName: String) {
        call(credentials, done = setOf(HTTP_NOT_FOUND)) { client, key ->
            RemoveFaceFromRecognizePersonRemoteOperation(name, childName, key).execute(client)
        }
    }

    override suspend fun moveFace(credentials: ClientCredentials, childName: String, from: String?, to: String) {
        call(credentials) { client, key -> MoveRecognizeFaceRemoteOperation(childName, from, to, key).execute(client) }
    }

    override suspend fun detections(credentials: ClientCredentials, path: String): List<RemoteDetection> =
        certificates.retrying {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                val client = clients.nextcloudClient(credentials)
                val result = ReadFileFaceDetectionsRemoteOperation(path).execute(client)
                if (!result.isSuccess) throw result.toNetworkException()
                result.resultData.orEmpty().map { detection ->
                    RemoteDetection(
                        clusterId = detection.clusterId?.takeIf { it >= 0 },
                        title = detection.title,
                        box = detection.box.toBox(),
                    )
                }
            }
        }

    /**
     * Runs [operation] with the account's key; a 403 fetches the key again once. Status codes in [done] count as
     * success (the change was made before).
     */
    private suspend fun <T> call(
        credentials: ClientCredentials,
        done: Set<Int> = emptySet(),
        operation: (NextcloudClient, String?) -> RemoteOperationResult<T>,
    ): T? = certificates.retrying {
        withContext(Dispatchers.IO) {
            @Suppress("DEPRECATION")
            val client = clients.nextcloudClient(credentials)
            val account = credentials.serverUrl + "\n" + credentials.userId
            var result = operation(client, key(client, account, refresh = false))
            if (result.httpCode == HTTP_FORBIDDEN) {
                PhotosLog.d(TAG, "Recognize key refused, fetching a new one")
                result = operation(client, key(client, account, refresh = true))
            }
            when {
                result.isSuccess -> result.resultData
                result.httpCode in done -> null
                else -> throw result.toNetworkException()
            }
        }
    }

    private fun key(client: NextcloudClient, account: String, refresh: Boolean): String? {
        val now = clock.millis()
        val known = keys[account]
        if (!refresh && known != null && now - known.fetchedAt < KEY_LIFETIME_MS) return known.value
        val result = GetRecognizeApiKeyRemoteOperation().execute(client)
        if (!result.isSuccess) {
            // Without the page, the request is tried without a key (Recognize 12 can do without).
            if (result.code.toFailure() != NetworkFailure.OTHER) throw result.toNetworkException()
            return null
        }
        val key = result.resultData?.key
        keys[account] = Key(key, now)
        return key
    }

    private fun RecognizePerson.toRemote() = RemotePerson(
        id = clusterId ?: name.toLongOrNull(),
        name = name,
        count = itemCount,
        coverFileId = coverFileId,
        coverBox = coverBox?.toBox(),
    )

    private fun RecognizeFacePhoto.toRemote() = RemoteFace(
        detectionId = detectionId,
        childName = childName,
        photo = photo.toRemotePhoto(),
        box = box?.toBox(),
    )

    private fun RecognizeFaceBox.toBox() = FaceBox(x, y, width, height)

    private companion object {
        const val TAG = "PeopleService"
        const val HTTP_NOT_FOUND = 404

        /** The web page's key works for 24 hours; it is fetched again after 20 (as iOS). */
        const val KEY_LIFETIME_MS = 20 * 60 * 60 * 1000L
    }
}
