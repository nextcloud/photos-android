/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.features

import android.net.Uri
import com.nextcloud.common.NextcloudClient
import com.nextcloud.common.OkHttpMethodBase
import com.nextcloud.operations.GetMethod
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.FilenameRules
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.dataOrThrow
import com.owncloud.android.lib.resources.status.CapabilityBooleanType
import com.owncloud.android.lib.resources.status.GetCapabilitiesRemoteOperation
import com.owncloud.android.lib.resources.status.OCCapability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Detects what the server supports (SPEC §5.2, as iOS §5.3): capabilities, then the Photos settings (config API, else
 * the web app's initial state, else defaults), then one probe per optional feature, run in parallel.
 */
@Singleton
class FeatureService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) {

    suspend fun detect(credentials: ClientCredentials): ServerFeatures = certificates.retrying {
        detectOnce(credentials)
    }

    private suspend fun detectOnce(credentials: ClientCredentials): ServerFeatures = withContext(Dispatchers.IO) {
        val client = clients.nextcloudClient(credentials)
        val capability = GetCapabilitiesRemoteOperation().execute(client).dataOrThrow()
        val (configSource, config) = photosConfig(client)
        coroutineScope {
            val dav = "${credentials.serverUrl}/remote.php/dav"
            val user = Uri.encode(credentials.userId)
            val photosDav = async { propfindExists(client, "$dav/photos/$user/") }
            val places = async { propfindExists(client, "$dav/photos/$user/places/") }
            val recognize = async { recognizePresent(client, "$dav/recognize/$user/") }
            val systemTags = async { propfindExists(client, "$dav/systemtags/") }
            val timelineDays = async { ocsOk(client, "/ocs/v2.php/apps/photos/api/v1/timeline/days?mediaType=all") }
            val searchProviders = async { ocsData(client, "/ocs/v2.php/search/providers") }
            val taskTypes = async { ocsData(client, "/ocs/v2.php/taskprocessing/tasktypes") }
            val albumProperties = async { albumProperties(client, "$dav/photos/$user") }
            val capabilities = async { ocsData(client, "/ocs/v2.php/cloud/capabilities") }
            listOf(photosDav, places, recognize, systemTags, timelineDays, searchProviders, taskTypes).awaitAll()
            listOf(albumProperties, capabilities).awaitAll()
            ServerFeatures(
                serverVersion = capability.versionString?.takeIf { it.isNotBlank() }
                    ?: throw NetworkException(NetworkFailure.NOT_NEXTCLOUD, "No version in capabilities"),
                themeColor = capability.serverColor?.takeIf { it.isNotBlank() },
                trashbin = capability.filesUndelete.isTrue,
                notifications = capability.supportsNotificationsV2.isTrue || capability.supportsNotificationsV1.isTrue,
                publicLinks = capability.filesSharingPublicEnabled.isTrue,
                sharing = capability.filesSharingApiEnabled != CapabilityBooleanType.FALSE,
                publicLinkPasswordEnforced = capability.filesSharingPublicPasswordEnforced.isTrue,
                publicLinkExpiryEnforced = capability.filesSharingPublicExpireDateEnforced.isTrue,
                sharingApi = FeatureParsers.sharingApi(capabilities.await()),
                photosDav = photosDav.await(),
                places = places.await(),
                recognize = recognize.await(),
                systemTags = systemTags.await(),
                timelineDays = timelineDays.await(),
                albumCover = albumProperties.await().cover,
                albumDescription = albumProperties.await().description,
                albumLastModified = albumProperties.await().lastModified,
                unifiedSearchPhotos = FeatureParsers.hasSearchProvider(searchProviders.await(), PHOTOS_SEARCH_PROVIDER),
                taskTypes = FeatureParsers.taskTypes(taskTypes.await()),
                configSource = configSource,
                photos = config,
                capabilitiesEtag = capability.etag?.takeIf { it.isNotBlank() },
                filenameRules = FilenameRules(
                    forbiddenCharacters = FeatureParsers.stringList(capability.forbiddenFilenameCharactersJson),
                    forbiddenExtensions = FeatureParsers.stringList(capability.forbiddenFilenameExtensionJson),
                    forbiddenNames = FeatureParsers.stringList(capability.forbiddenFilenamesJson),
                    forbiddenBaseNames = FeatureParsers.stringList(capability.forbiddenFilenameBaseNamesJson),
                    windowsCompatible = capability.isWCFEnabled.isTrue,
                ),
            )
        }
    }

    private fun photosConfig(client: NextcloudClient): Pair<ServerFeatures.ConfigSource, PhotosConfig> {
        ocsData(client, "/ocs/v2.php/apps/photos/api/v1/config")?.let { data ->
            (data as? JsonObject)?.let(FeatureParsers::configFromApi)?.let {
                return ServerFeatures.ConfigSource.CONFIG_API to
                    it
            }
        }
        val page = request(client, GetMethod(client.baseUri.toString() + "/index.php/apps/photos/", false))
        if (page?.first == HttpURLConnection.HTTP_OK) {
            val state = InitialStateParser.parse(page.second)
            if (state.isNotEmpty()) {
                return ServerFeatures.ConfigSource.INITIAL_STATE to
                    InitialStateParser.toConfig(state)
            }
        }
        return ServerFeatures.ConfigSource.DEFAULTS to PhotosConfig()
    }

    /**
     * The extended album properties (as iOS `FeatureDetector`): asked for on the user's albums, or on the albums
     * shared with the user when there are none; a server without them answers them in a 404 propstat.
     */
    private fun albumProperties(client: NextcloudClient, home: String): AlbumProperties =
        listOf("albums", "sharedalbums").firstNotNullOfOrNull { albums ->
            request(client, DavMethod.propfind("$home/$albums/", 1, EXTENDED_ALBUM_PROPS))
                ?.takeIf { it.first == DavMethod.MULTI_STATUS }
                ?.let { FeatureParsers.albumProperties(it.second) }
        } ?: AlbumProperties()

    private fun propfindExists(client: NextcloudClient, url: String): Boolean =
        request(client, DavMethod.propfind(url))?.first == DavMethod.MULTI_STATUS

    /** Recognize's DAV root: 404 when the app is missing, 207 or 403 (no key) when it is installed. */
    private fun recognizePresent(client: NextcloudClient, url: String): Boolean =
        request(client, DavMethod.propfind(url))?.first.let {
            it == DavMethod.MULTI_STATUS || it == HttpURLConnection.HTTP_FORBIDDEN
        }

    private fun ocsOk(client: NextcloudClient, path: String): Boolean = ocsData(client, path) != null

    private fun ocsData(client: NextcloudClient, path: String): JsonElement? {
        val (status, body) = request(client, GetMethod(client.baseUri.toString() + path, true)) ?: return null
        if (status != HttpURLConnection.HTTP_OK) return null
        return FeatureParsers.ocsData(body)
    }

    private fun request(client: NextcloudClient, method: OkHttpMethodBase): Pair<Int, String>? = try {
        val status = client.execute(method)
        status to method.getResponseBodyAsString()
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        // A failed probe means "not available"; the feature stays hidden.
        PhotosLog.d(TAG, "Probe failed: ${e.javaClass.simpleName}")
        null
    } finally {
        method.releaseConnection()
    }

    private val CapabilityBooleanType?.isTrue get() = this == CapabilityBooleanType.TRUE

    private companion object {
        const val PHOTOS_SEARCH_PROVIDER = "photos_albums"
        const val EXTENDED_ALBUM_PROPS = "<nc:cover/><nc:description/><d:getlastmodified/>"
        const val TAG = "FeatureService"
    }
}

/** Which of the extended album properties the server has (photos-extended-api.md §4.1). */
data class AlbumProperties(
    val cover: Boolean = false,
    val description: Boolean = false,
    val lastModified: Boolean = false,
)

/** Pure parsing of the feature-detection responses; unit-tested with the photos-apple fixtures. */
object FeatureParsers {
    private val json = Json { ignoreUnknownKeys = true }

    /** `ocs.data` of a successful OCS response, null for errors and non-OCS bodies. */
    fun ocsData(body: String): JsonElement? = runCatching {
        val ocs = json.parseToJsonElement(body).jsonObject["ocs"]?.jsonObject ?: return null
        val status = ocs["meta"]?.jsonObject?.get("statuscode")?.jsonPrimitive?.content?.toIntOrNull()
        if (status != OCS_OK_V1 && status != OCS_OK_V2) return null
        ocs["data"]
    }.getOrNull()

    /** search/providers: a list of providers with an "id". */
    fun hasSearchProvider(data: JsonElement?, id: String): Boolean =
        (data as? JsonArray)?.any { (it as? JsonObject)?.get("id")?.jsonPrimitive?.content == id } == true

    /** taskprocessing/tasktypes: "types" is an object keyed by task type id (an empty list when there are none). */
    fun taskTypes(data: JsonElement?): Set<String> = when (val types = (data as? JsonObject)?.get("types")) {
        is JsonObject -> types.keys
        else -> emptySet()
    }

    private val responses = Regex("<d:response>(.*?)</d:response>", RegexOption.DOT_MATCHES_ALL)
    private val propstats = Regex("<d:propstat>(.*?)</d:propstat>", RegexOption.DOT_MATCHES_ALL)
    private val lastModified = Regex("<d:getlastmodified>([^<]+)</d:getlastmodified>")

    /**
     * Which extended album properties the first album of a Depth 1 listing has (in a 200 propstat); null when the
     * listing has no album. An album's `getlastmodified` counts only when it is a real time (stock Photos answers 404).
     */
    fun albumProperties(xml: String): AlbumProperties? {
        val album = responses.findAll(xml).drop(1).firstOrNull()?.groupValues?.get(1) ?: return null
        val found = propstats.findAll(album).map { it.groupValues[1] }.filter { "200 OK" in it }.joinToString("")
        val modified = lastModified.find(found)?.groupValues?.get(1)?.let { date ->
            runCatching { ZonedDateTime.parse(date.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond() }
                .getOrNull()
        }
        return AlbumProperties(
            cover = "<nc:cover" in found,
            description = "<nc:description" in found,
            lastModified = modified != null && modified > 0,
        )
    }

    /**
     * The Sharing app's API (Nextcloud 36+, `/ocs/v2.php/apps/sharing/api/v1`): its capability `sharing.api_versions`
     * has "v1". The files_sharing capability does not count. android-library does not parse it, so feature detection
     * reads the capabilities once more for it.
     */
    fun sharingApi(data: JsonElement?): Boolean =
        (((data as? JsonObject)?.get("capabilities") as? JsonObject)?.get("sharing") as? JsonObject)
            ?.get("api_versions")
            .let { it as? JsonArray }
            ?.any { (it as? JsonPrimitive)?.content == SHARING_API_VERSION } == true

    /** The companion config API (iOS SERVER-COMPANION §S1) has the same keys as the initial state. */
    fun configFromApi(data: JsonObject): PhotosConfig? =
        data.takeIf { it.isNotEmpty() }?.let { InitialStateParser.toConfig(it) }

    /** A JSON array of strings as android-library keeps the `files.forbidden_filename*` capabilities; else empty. */
    fun stringList(json: String?): List<String> = runCatching {
        if (json.isNullOrBlank()) return emptyList()
        (this.json.parseToJsonElement(json) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
    }.getOrDefault(emptyList())

    private const val SHARING_API_VERSION = "v1"
    private const val OCS_OK_V1 = 100
    private const val OCS_OK_V2 = 200
}
