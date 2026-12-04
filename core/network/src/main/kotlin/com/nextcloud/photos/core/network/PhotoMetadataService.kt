/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import android.net.Uri
import com.nextcloud.photos.core.network.features.DavMethod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A photo's EXIF as the server read it (stock Nextcloud 28+, `nc:metadata-photos-exif` and `-ifd0`), asked for per
 * photo when the info pane opens (iOS §5.1: EXIF is fetched lazily and cached). Moves to android-library with the
 * Photos props work (SPEC §15.1).
 */
@Singleton
class PhotoMetadataService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) {
    /** EXIF and IFD0 tags of the file at [path] (below the user's files root), merged; empty if the server has none. */
    suspend fun exifTags(credentials: ClientCredentials, path: String): Map<String, String> = certificates.retrying {
        withContext(Dispatchers.IO) {
            val client = clients.nextcloudClient(credentials)
            val segments = path.split('/').filter { it.isNotEmpty() }.joinToString("/") { Uri.encode(it) }
            val url = "${credentials.serverUrl}/remote.php/dav/files/${Uri.encode(credentials.userId)}/$segments"
            val method = DavMethod.propfind(url, depth = 0, properties = PROPERTIES)
            val (status, body) = try {
                client.execute(method) to method.getResponseBodyAsString()
            } finally {
                method.releaseConnection()
            }
            if (status != DavMethod.MULTI_STATUS) {
                throw NetworkException(NetworkFailure.OTHER, "exif: HTTP $status", httpStatus = status)
            }
            ExifXml.tags(body)
        }
    }

    /**
     * EXIF of many files at once (TL-2: their capture offsets), with one SEARCH for the file ids over the user's files.
     * Files the server does not list (deleted, no access) are missing from the answer.
     */
    suspend fun exifOfFiles(credentials: ClientCredentials, fileIds: Collection<Long>): List<FileExif> {
        if (fileIds.isEmpty()) return emptyList()
        return certificates.retrying {
            withContext(Dispatchers.IO) {
                val client = clients.nextcloudClient(credentials)
                val method = DavMethod.search(
                    "${credentials.serverUrl}/remote.php/dav/",
                    searchBody(credentials.userId, fileIds),
                )
                val (status, body) = try {
                    client.execute(method) to method.getResponseBodyAsString()
                } finally {
                    method.releaseConnection()
                }
                if (status != DavMethod.MULTI_STATUS) {
                    throw NetworkException(NetworkFailure.OTHER, "exif search: HTTP $status", httpStatus = status)
                }
                ExifXml.files(body)
            }
        }
    }

    private fun searchBody(userId: String, fileIds: Collection<Long>): String {
        val conditions = fileIds.joinToString("") {
            "<d:eq><d:prop><oc:fileid/></d:prop><d:literal>$it</d:literal></d:eq>"
        }
        val where = if (fileIds.size == 1) conditions else "<d:or>$conditions</d:or>"
        return """<?xml version="1.0"?><d:searchrequest xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns" """ +
            """xmlns:nc="http://nextcloud.org/ns"><d:basicsearch><d:select><d:prop><oc:fileid/><d:getetag/>""" +
            """<nc:metadata-photos-exif/></d:prop></d:select><d:from><d:scope>""" +
            """<d:href>/files/${Uri.encode(userId)}</d:href><d:depth>infinity</d:depth></d:scope></d:from>""" +
            """<d:where>$where</d:where></d:basicsearch></d:searchrequest>"""
    }

    private companion object {
        const val PROPERTIES = "<nc:metadata-photos-exif/><nc:metadata-photos-ifd0/>"
    }
}

/** EXIF tags of one file, for the version [etag]. */
data class FileExif(val fileId: Long, val etag: String, val tags: Map<String, String>)

/** Reads the tags out of a PROPFIND answer with `metadata-photos-exif` / `-ifd0` (pure, unit-tested). */
object ExifXml {
    private val block = Regex(
        """<(?:[\w-]+:)?metadata-photos-(?:exif|ifd0)>(.*?)</(?:[\w-]+:)?metadata-photos-(?:exif|ifd0)>""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val leaf = Regex("""<([A-Za-z_][\w.-]*)>([^<]*)</\1>""")
    private val response = Regex("""<(?:[\w-]+:)?response>(.*?)</(?:[\w-]+:)?response>""", RegexOption.DOT_MATCHES_ALL)
    private val fileIdTag = Regex("""<(?:[\w-]+:)?fileid>\s*(\d+)\s*</""")
    private val etagTag = Regex("""<(?:[\w-]+:)?getetag>([^<]*)</""")
    private val offsetShape = Regex("""[+-]\d{2}:?\d{2}""")
    private const val OFFSET_TIME_ORIGINAL = "OffsetTimeOriginal"
    private const val LEGACY_OFFSET_TAG = "UndefinedTag__x____"
    private const val LEGACY_OFFSET_TAGS = 3

    /**
     * Tag name → text. Values the server could not give as UTF-8 come as "base64:…" and are left out (nothing the info
     * pane shows is binary); IFD0 wins over EXIF for the few tags both have.
     */
    fun tags(xml: String): Map<String, String> {
        val leaves = block.findAll(xml)
            .flatMap { leaf.findAll(it.groupValues[1]) }
            .map { it.groupValues[1] to unescape(it.groupValues[2]) }
            .filterNot { (_, value) -> value.startsWith("base64:") }
            .toList()
        val tags = leaves.toMap()
        if (OFFSET_TIME_ORIGINAL in tags) return tags
        val offset = legacyOffset(leaves.filter { it.first == LEGACY_OFFSET_TAG }.map { it.second })
        return if (offset == null) tags else tags + (OFFSET_TIME_ORIGINAL to offset)
    }

    /**
     * Before Photos 7 (Nextcloud 34) the server names the EXIF offset tags as PHP does, "UndefinedTag:0x9010" to
     * "…0x9012" (`OffsetTime`, `OffsetTimeOriginal`, `OffsetTimeDigitized`), and its XML turns every character but
     * letters into "_": all three arrive as `UndefinedTag__x____`, in tag order. The capture offset is the one value
     * they agree on, or the middle one of three.
     */
    private fun legacyOffset(values: List<String>): String? {
        val offsets = values.map { it.trim() }.filter { offsetShape.matches(it) }
        return when {
            offsets.isEmpty() -> null
            offsets.distinct().size == 1 -> offsets.first()
            offsets.size == LEGACY_OFFSET_TAGS -> offsets[1]
            else -> null
        }
    }

    /**
     * The tags of each file of a multi-status answer (SEARCH or PROPFIND with `oc:fileid` and `d:getetag`), by file
     * id; files without EXIF have empty tags.
     */
    fun files(xml: String): List<FileExif> = response.findAll(xml).mapNotNull { match ->
        val body = match.groupValues[1]
        val fileId = fileIdTag.find(body)?.groupValues?.get(1)?.toLongOrNull() ?: return@mapNotNull null
        val etag = etagTag.find(body)?.groupValues?.get(1)?.let(::unescape)?.trim('"').orEmpty()
        FileExif(fileId, etag, tags(body))
    }.toList()

    private fun unescape(text: String): String = text
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}
