/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.features

import com.nextcloud.common.OkHttpMethodBase
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * A WebDAV request with an XML body, run through android-library's NextcloudClient. Used for the feature probes;
 * the Photos operations themselves move to android-library with the M1 work (SPEC §15.1).
 */
internal class DavMethod(uri: String, private val method: String, private val body: String, depth: Int?) :
    OkHttpMethodBase(uri, false) {

    init {
        depth?.let { addRequestHeader("Depth", it.toString()) }
    }

    override fun applyType(temp: Request.Builder) {
        temp.method(method, body.toRequestBody("application/xml; charset=utf-8".toMediaType()))
    }

    companion object {
        const val MULTI_STATUS = 207

        fun propfind(uri: String, depth: Int = 0, properties: String = "<d:resourcetype/>") = DavMethod(
            uri = uri,
            method = "PROPFIND",
            body = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns" """ +
                """xmlns:nc="http://nextcloud.org/ns"><d:prop>$properties</d:prop></d:propfind>""",
            depth = depth,
        )

        /** A WebDAV SEARCH (RFC 5323) at the DAV root, for example `<server>/remote.php/dav/`. */
        fun search(uri: String, body: String) = DavMethod(uri = uri, method = "SEARCH", body = body, depth = null)
    }
}
