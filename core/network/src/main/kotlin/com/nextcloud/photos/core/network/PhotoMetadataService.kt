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

    private companion object {
        const val PROPERTIES = "<nc:metadata-photos-exif/><nc:metadata-photos-ifd0/>"
    }
}

/** Reads the tags out of a PROPFIND answer with `metadata-photos-exif` / `-ifd0` (pure, unit-tested). */
object ExifXml {
    private val block = Regex(
        """<(?:[\w-]+:)?metadata-photos-(?:exif|ifd0)>(.*?)</(?:[\w-]+:)?metadata-photos-(?:exif|ifd0)>""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val leaf = Regex("""<([A-Za-z_][\w.-]*)>([^<]*)</\1>""")

    /**
     * Tag name → text. Values the server could not give as UTF-8 come as "base64:…" and are left out (nothing the info
     * pane shows is binary); IFD0 wins over EXIF for the few tags both have.
     */
    fun tags(xml: String): Map<String, String> = block.findAll(xml)
        .flatMap { leaf.findAll(it.groupValues[1]) }
        .map { it.groupValues[1] to unescape(it.groupValues[2]) }
        .filterNot { (_, value) -> value.startsWith("base64:") }
        .toMap()

    private fun unescape(text: String): String = text
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}
