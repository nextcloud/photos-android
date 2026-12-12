/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.Assume.assumeTrue

/**
 * The Nextcloud of scripts/test-server.sh, as the emulator sees it (10.0.2.2 is the host). Given as instrumentation
 * arguments testServer and testServerTls; tests are skipped without them.
 */
object TestServer {
    private val arguments get() = InstrumentationRegistry.getArguments()

    val url: String get() = arguments.getString("testServer").orEmpty().also {
        assumeTrue("No testServer", it.isNotEmpty())
    }

    val tlsUrl: String get() = arguments.getString("testServerTls").orEmpty().also {
        assumeTrue("No testServerTls", it.isNotEmpty())
    }

    const val USER = "admin"
    private const val PASSWORD = "admin"

    /** A new app password for [USER], as the QR code in the web settings would carry. */
    fun createAppPassword(): String {
        val request = Request.Builder()
            .url("$url/ocs/v2.php/core/getapppassword?format=json")
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .header("OCS-APIRequest", "true")
            .build()
        OkHttpClient().newCall(request).execute().use { response ->
            check(response.isSuccessful) { "getapppassword: HTTP ${response.code}" }
            return JSONObject(
                response.body.string(),
            ).getJSONObject("ocs").getJSONObject("data").getString("apppassword")
        }
    }

    /** nc://login link with the app password (SPEC §5.1), the same content as the web's QR code. */
    fun loginLink(server: String, password: String = createAppPassword()): Uri =
        Uri.parse("nc://login/server:$server&user:$USER&password:$password")

    private val client = OkHttpClient()

    /** File names and favourite flags below /Photos, read with PROPFIND as the server sees them. */
    fun photosFolder(): Map<String, Boolean> {
        val body = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">""" +
            """<d:prop><oc:favorite/></d:prop></d:propfind>"""
        val request = Request.Builder()
            .url("$url/remote.php/dav/files/$USER/Photos/")
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .header("Depth", "1")
            .method("PROPFIND", body.toRequestBody("application/xml".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            val xml = response.body.string()
            return Regex(
                """<d:response>.*?<d:href>([^<]+)</d:href>.*?<oc:favorite>(\d)</oc:favorite>.*?</d:response>""",
                RegexOption.DOT_MATCHES_ALL,
            )
                .findAll(xml)
                .map { Uri.decode(it.groupValues[1].substringAfterLast('/')) to (it.groupValues[2] == "1") }
                .filter { it.first.isNotEmpty() }
                .toMap()
        }
    }

    /** Sets or clears the favourite flag of a file in /Photos (to leave the server as the tests found it). */
    fun setFavorite(name: String, favorite: Boolean) {
        val body = """<?xml version="1.0"?><d:propertyupdate xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">""" +
            """<d:set><d:prop><oc:favorite>${if (favorite) 1 else 0}</oc:favorite></d:prop></d:set></d:propertyupdate>"""
        val request = Request.Builder()
            .url("$url/remote.php/dav/files/$USER/Photos/" + Uri.encode(name))
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .method("PROPPATCH", body.toRequestBody("application/xml".toMediaType()))
            .build()
        client.newCall(request).execute().close()
    }

    /**
     * Uploads [bytes] as /Photos/[name] (fixtures the sample files lack, such as videos and motion photos), with the
     * modification time [mtime] (epoch seconds) when given.
     */
    fun upload(name: String, bytes: ByteArray, mtime: Long? = null) {
        val request = Request.Builder()
            .url("$url/remote.php/dav/files/$USER/Photos/" + Uri.encode(name))
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .apply { mtime?.let { header("X-OC-MTime", it.toString()) } }
            .put(bytes.toRequestBody())
            .build()
        client.newCall(request).execute().use { check(it.isSuccessful) { "PUT $name: HTTP ${it.code}" } }
    }

    /** Copies /Photos/[from] to /Photos/[to] on the server (the copy keeps the photo's EXIF). */
    fun copy(from: String, to: String) {
        val photos = "$url/remote.php/dav/files/$USER/Photos/"
        val request = Request.Builder()
            .url(photos + Uri.encode(from))
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .header("Destination", photos + Uri.encode(to))
            .method("COPY", null)
            .build()
        client.newCall(request).execute().use { check(it.isSuccessful) { "COPY $from: HTTP ${it.code}" } }
    }

    /** Deletes /Photos/[name]. */
    fun delete(name: String) {
        val request = Request.Builder()
            .url("$url/remote.php/dav/files/$USER/Photos/" + Uri.encode(name))
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .delete()
            .build()
        client.newCall(request).execute().close()
    }

    /** How many files the album [name] has, or null when there is no such album (AL-1). */
    fun albumItemCount(name: String): Int? {
        val request = Request.Builder()
            .url("$url/remote.php/dav/photos/$USER/albums/" + Uri.encode(name))
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .header("Depth", "1")
            .method("PROPFIND", ALLPROP.toRequestBody("application/xml".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == HTTP_NOT_FOUND) return null
            // The album itself and one response per file.
            return Regex("<d:response>").findAll(response.body.string()).count() - 1
        }
    }

    /** Deletes the album [name] if it is there (the photos stay). */
    fun deleteAlbum(name: String) {
        val request = Request.Builder()
            .url("$url/remote.php/dav/photos/$USER/albums/" + Uri.encode(name))
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .delete()
            .build()
        client.newCall(request).execute().close()
    }

    /** Whether [path] (below the user's files, "/InstantUpload/Camera") exists on the server. */
    fun exists(path: String): Boolean {
        val request = Request.Builder()
            .url("$url/remote.php/dav/files/$USER" + path.split('/').joinToString("/") { Uri.encode(it) })
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .header("Depth", "0")
            .method("PROPFIND", ALLPROP.toRequestBody("application/xml".toMediaType()))
            .build()
        client.newCall(request).execute().use { response -> return response.code != HTTP_NOT_FOUND }
    }

    /** Creates an empty album [name]. */
    fun createAlbum(name: String) {
        val request = Request.Builder()
            .url("$url/remote.php/dav/photos/$USER/albums/" + Uri.encode(name))
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .method("MKCOL", null)
            .build()
        client.newCall(request).execute().close()
    }

    /** Deletes [path] (below the user's files) if it is there. */
    fun deletePath(path: String) {
        val request = Request.Builder()
            .url("$url/remote.php/dav/files/$USER" + path.split('/').joinToString("/") { Uri.encode(it) })
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .delete()
            .build()
        client.newCall(request).execute().close()
    }

    /** Names of [USER]'s own albums. */
    fun albumNames(): Set<String> {
        val request = Request.Builder()
            .url("$url/remote.php/dav/photos/$USER/albums/")
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .header("Depth", "1")
            .method("PROPFIND", COLLABORATORS.toRequestBody("application/xml".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            return Regex("<d:href>([^<]+)</d:href>").findAll(response.body.string())
                .map { Uri.decode(it.groupValues[1].trimEnd('/').substringAfterLast('/')) }
                .filter { it.isNotEmpty() && it != "albums" }
                .toSet()
        }
    }

    /** The album's `nc:collaborators` as the server sends them (XML), for checks with `contains`. */
    fun albumCollaborators(name: String): String {
        val request = Request.Builder()
            .url("$url/remote.php/dav/photos/$USER/albums/" + Uri.encode(name))
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .header("Depth", "0")
            .method("PROPFIND", COLLABORATORS.toRequestBody("application/xml".toMediaType()))
            .build()
        return client.newCall(request).execute().use { it.body.string() }
    }

    /**
     * An album [name] with /Photos/[photo] and a public link (SH-6); returns the link's token. Delete it with
     * [deleteAlbum].
     */
    fun publicAlbum(name: String, photo: String): String {
        createAlbum(name)
        val album = "$url/remote.php/dav/photos/$USER/albums/" + Uri.encode(name)
        val copy = Request.Builder()
            .url("$url/remote.php/dav/files/$USER/Photos/" + Uri.encode(photo))
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .header("Destination", album + "/" + Uri.encode(photo))
            .method("COPY", null)
            .build()
        client.newCall(copy).execute().use { check(it.isSuccessful) { "COPY $photo: HTTP ${it.code}" } }
        val link = Request.Builder()
            .url(album)
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .method("PROPPATCH", PUBLIC_LINK.toRequestBody("application/xml".toMediaType()))
            .build()
        client.newCall(link).execute().close()
        return Regex("<id>([^<]+)</id>").find(albumCollaborators(name))?.groupValues?.get(1)
            ?: error("No public link for $name")
    }

    private const val PUBLIC_LINK =
        """<?xml version="1.0"?><d:propertyupdate xmlns:d="DAV:" xmlns:nc="http://nextcloud.org/ns">""" +
            """<d:set><d:prop><nc:collaborators>[{"id":"","type":3}]</nc:collaborators></d:prop></d:set>""" +
            "</d:propertyupdate>"

    /** bob of scripts/test-server.sh, who shares albums with [USER] (SH-3). */
    private const val BOB = "bob"
    private const val BOB_PASSWORD = "bob-Photos-2026"

    private fun asBob(builder: Request.Builder) =
        client.newCall(builder.header("Authorization", Credentials.basic(BOB, BOB_PASSWORD)).build()).execute()

    /** bob creates the album [name] with his photo Frog.jpg and shares it with [USER] (SH-3). */
    fun shareAlbumFromBob(name: String) {
        val home = "$url/remote.php/dav/files/$BOB/"
        // The first request of a user copies the sample photos into the account.
        asBob(Request.Builder().url(home).header("Depth", "0").method("PROPFIND", null)).close()
        val album = "$url/remote.php/dav/photos/$BOB/albums/" + Uri.encode(name)
        asBob(Request.Builder().url(album).method("MKCOL", null)).use { check(it.isSuccessful) { "MKCOL ${it.code}" } }
        asBob(
            Request.Builder().url(
                home + "Photos/Frog.jpg",
            ).header("Destination", "$album/Frog.jpg").method("COPY", null),
        ).use { check(it.isSuccessful) { "COPY ${it.code}" } }
        val share = """<?xml version="1.0"?><d:propertyupdate xmlns:d="DAV:" xmlns:nc="http://nextcloud.org/ns">""" +
            """<d:set><d:prop><nc:collaborators>[{"id":"$USER","label":"$USER","type":0}]</nc:collaborators>""" +
            "</d:prop></d:set></d:propertyupdate>"
        asBob(
            Request.Builder().url(album).method("PROPPATCH", share.toRequestBody("application/xml".toMediaType())),
        ).use { check(it.isSuccessful) { "PROPPATCH ${it.code}" } }
    }

    /** bob shares his folder [folder] (made here, with a new photo) with [USER] (SH-8, partner sharing). */
    fun shareFolderFromBob(folder: String) {
        val home = "$url/remote.php/dav/files/$BOB/"
        asBob(Request.Builder().url(home).header("Depth", "0").method("PROPFIND", null)).close()
        asBob(Request.Builder().url(home + Uri.encode(folder)).method("MKCOL", null))
            .use { check(it.isSuccessful) { "MKCOL ${it.code}" } }
        // A new photo without EXIF: dated now, so it is at the top of the Library.
        asBob(
            Request.Builder().url(home + Uri.encode(folder) + "/IMG_partner.jpg")
                .put(java.util.Base64.getDecoder().decode(TINY_JPEG).toRequestBody()),
        ).use { check(it.isSuccessful) { "PUT ${it.code}" } }
        val form = "path=" + Uri.encode("/$folder") + "&shareType=0&shareWith=$USER&permissions=1"
        asBob(
            Request.Builder().url("$url/ocs/v2.php/apps/files_sharing/api/v1/shares")
                .header("OCS-APIRequest", "true")
                .post(form.toRequestBody("application/x-www-form-urlencoded".toMediaType())),
        ).use { check(it.isSuccessful) { "Share ${it.code}" } }
    }

    /** bob deletes his folder [folder] (and so its share). */
    fun deleteBobsFolder(folder: String) {
        asBob(Request.Builder().url("$url/remote.php/dav/files/$BOB/" + Uri.encode(folder)).delete()).close()
    }

    /** `nc:collaborators` of bob's album [name] (XML), for checks with `contains`. */
    fun bobsAlbumCollaborators(name: String): String = asBob(
        Request.Builder()
            .url("$url/remote.php/dav/photos/$BOB/albums/" + Uri.encode(name))
            .header("Depth", "0")
            .method("PROPFIND", COLLABORATORS.toRequestBody("application/xml".toMediaType())),
    ).use { it.body.string() }

    /** bob deletes his album [name]. */
    fun deleteBobsAlbum(name: String) {
        asBob(Request.Builder().url("$url/remote.php/dav/photos/$BOB/albums/" + Uri.encode(name)).delete()).close()
    }

    private const val HTTP_NOT_FOUND = 404

    /** A 1×1 JPEG. */
    private const val TINY_JPEG =
        "/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////" +
            "////////////////////////////wgALCAABAAEBAREA/8QAFBABAAAAAAAAAAAAAAAAAAAAAP/aAAgBAQABPxA="
    private const val ALLPROP = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:allprop/></d:propfind>"""
    private const val COLLABORATORS =
        """<?xml version="1.0"?><d:propfind xmlns:d="DAV:" xmlns:nc="http://nextcloud.org/ns">""" +
            "<d:prop><nc:collaborators/></d:prop></d:propfind>"

    /**
     * Skips the test unless the server has the Sharing app's API (Nextcloud 36+, `sharing.api_versions` with "v1"),
     * which "Share via Nextcloud" needs (SH-7).
     */
    fun assumeSharingApi() {
        val request = Request.Builder()
            .url("$url/ocs/v2.php/cloud/capabilities?format=json")
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .header("OCS-APIRequest", "true")
            .build()
        val versions = client.newCall(request).execute().use { response ->
            JSONObject(response.body.string()).getJSONObject("ocs").getJSONObject("data")
                .getJSONObject("capabilities").optJSONObject("sharing")?.optJSONArray("api_versions")
        }
        val v1 = versions != null && (0 until versions.length()).any { versions.optString(it) == "v1" }
        assumeTrue("The server has no Sharing API (Nextcloud 36+)", v1)
    }

    /** "admin@10.0.2.2:8089", as the app labels the account. */
    fun label(server: String) = "$USER@" + server.substringAfter("://")

    /** The names of the system tags of the photo [name] in /Photos (SPEC §7.10). */
    fun tagsOf(name: String): Set<String> {
        val fileId = propfind("$url/remote.php/dav/files/$USER/Photos/" + Uri.encode(name), FILE_ID, depth = "0")
            .let { Regex("<oc:fileid>(\\d+)</oc:fileid>").find(it)?.groupValues?.get(1) } ?: return emptySet()
        return names(propfind("$url/remote.php/dav/systemtags-relations/files/$fileId/", TAG_NAMES, depth = "1"))
    }

    /**
     * The capture time (`nc:metadata-photos-original_date_time`, epoch seconds) and the position
     * (`nc:metadata-photos-gps`) the server has for /Photos/[name] (SPEC §7.16).
     */
    fun photoMetadata(name: String): Pair<Long?, Pair<Double, Double>?> {
        val xml = propfind("$url/remote.php/dav/files/$USER/Photos/" + Uri.encode(name), PHOTO_METADATA, depth = "0")
        val time = Regex("<nc:metadata-photos-original_date_time>(\\d+)<").find(xml)?.groupValues?.get(1)?.toLong()
        val gps = Regex("<nc:metadata-photos-gps>(.*?)</nc:metadata-photos-gps>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)
        val latitude = gps?.let { Regex("<(?:\\w+:)?latitude>([-\\d.]+)<").find(it)?.groupValues?.get(1)?.toDouble() }
        val longitude = gps?.let { Regex("<(?:\\w+:)?longitude>([-\\d.]+)<").find(it)?.groupValues?.get(1)?.toDouble() }
        return time to if (latitude != null && longitude != null) latitude to longitude else null
    }

    /** Deletes the system tag [name] if it is there. */
    fun deleteTag(name: String) {
        val tags = propfind("$url/remote.php/dav/systemtags/", TAG_NAMES, depth = "1")
        Regex("<oc:id>(\\d+)</oc:id><oc:display-name>([^<]*)</oc:display-name>").findAll(tags)
            .filter { it.groupValues[2] == name }
            .forEach { match ->
                val request = Request.Builder()
                    .url("$url/remote.php/dav/systemtags/" + match.groupValues[1])
                    .header("Authorization", Credentials.basic(USER, PASSWORD))
                    .delete()
                    .build()
                client.newCall(request).execute().close()
            }
    }

    /**
     * Skips the test unless the server has Recognize with the faces of scripts/recognize-faces.sh (a person "Anna"),
     * and returns the Recognize API key the Photos page gives.
     */
    fun assumeRecognizeFaces(): String {
        val page = Request.Builder()
            .url("$url/index.php/apps/photos/")
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .build()
        val key = client.newCall(page).execute().use { response ->
            Regex("""id="initial-state-photos-recognizeApiKey" value="([^"]*)"""").find(response.body.string())
                ?.groupValues?.get(1)
                ?.let { String(android.util.Base64.decode(it, android.util.Base64.DEFAULT)).trim('"') }
        }
        assumeTrue("The server has no Recognize", key != null)
        assumeTrue("No faces from scripts/recognize-faces.sh", ANNA in people(key!!))
        return key
    }

    /** The names of the people Recognize lists. */
    fun people(key: String): Set<String> {
        val request = Request.Builder()
            .url("$url/remote.php/dav/recognize/$USER/faces/")
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .header("X-Recognize-Api-Key", key)
            .header("Depth", "1")
            .method("PROPFIND", RESOURCE_TYPE.toRequestBody("application/xml".toMediaType()))
            .build()
        val xml = client.newCall(request).execute().use { it.body.string() }
        return Regex("<d:href>/remote.php/dav/recognize/$USER/faces/([^<]+)/</d:href>").findAll(xml)
            .map { Uri.decode(it.groupValues[1]) }
            .toSet()
    }

    /** Renames a person of Recognize (to put a name back after a test). */
    fun renamePerson(key: String, name: String, newName: String) {
        val base = "$url/remote.php/dav/recognize/$USER/faces/"
        val request = Request.Builder()
            .url(base + Uri.encode(name))
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .header("X-Recognize-Api-Key", key)
            .header("Destination", base + Uri.encode(newName))
            .method("MOVE", null)
            .build()
        client.newCall(request).execute().close()
    }

    const val ANNA = "Anna"

    private fun propfind(target: String, body: String, depth: String): String {
        val request = Request.Builder()
            .url(target)
            .header("Authorization", Credentials.basic(USER, PASSWORD))
            .header("Depth", depth)
            .method("PROPFIND", body.toRequestBody("application/xml".toMediaType()))
            .build()
        return client.newCall(request).execute().use { it.body.string() }
    }

    private fun names(xml: String): Set<String> =
        Regex("<oc:display-name>([^<]*)</oc:display-name>").findAll(xml).map { it.groupValues[1] }.toSet()

    private const val FILE_ID =
        """<?xml version="1.0"?><d:propfind xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">""" +
            "<d:prop><oc:fileid/></d:prop></d:propfind>"
    private const val PHOTO_METADATA =
        """<?xml version="1.0"?><d:propfind xmlns:d="DAV:" xmlns:nc="http://nextcloud.org/ns">""" +
            "<d:prop><nc:metadata-photos-original_date_time/><nc:metadata-photos-gps/></d:prop></d:propfind>"
    private const val RESOURCE_TYPE =
        """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/></d:prop></d:propfind>"""
    private const val TAG_NAMES =
        """<?xml version="1.0"?><d:propfind xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">""" +
            "<d:prop><oc:id/><oc:display-name/></d:prop></d:propfind>"
}
