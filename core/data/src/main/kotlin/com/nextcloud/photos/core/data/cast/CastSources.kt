/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.cast

import com.nextcloud.photos.core.data.media.AccountHttp
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject

/** Where the TV's photo or video comes from on the Nextcloud server. */
interface CastSources {
    suspend fun source(account: Account, item: MediaItem): CastSource
}

/**
 * Photos as a preview sized for a TV (the Photos app's preview, the core one as fallback): HEIC and RAW photos show
 * too, and the TV loads far less than the original. Videos as the file itself, with seeking (`Range`).
 */
class AccountCastSources @Inject constructor(private val http: AccountHttp) : CastSources {
    override suspend fun source(account: Account, item: MediaItem): CastSource {
        val urls = if (item.kind == MediaKind.VIDEO) {
            listOf(http.davUrl(account, item.path))
        } else {
            listOf(
                http.previewUrl(account, item.fileId, TV_PREVIEW_SIZE),
                http.corePreviewUrl(account, item.fileId, TV_PREVIEW_SIZE),
            )
        }
        return HttpCastSource(http.client(account), urls)
    }

    private companion object {
        /** A 1080p TV's longer side. */
        const val TV_PREVIEW_SIZE = 1920
    }
}

/** Reads the first of [urls] the server answers, with the account's authenticated [client]. */
internal class HttpCastSource(private val client: OkHttpClient, private val urls: List<String>) : CastSource {
    override suspend fun open(range: String?): CastResponse = withContext(Dispatchers.IO) {
        var result: CastResponse? = null
        for ((index, url) in urls.withIndex()) {
            val request = Request.Builder().url(url).apply { range?.let { header("Range", it) } }.build()
            val response = client.newCall(request).execute()
            val last = index == urls.lastIndex
            if (response.isSuccessful || response.code == RANGE_NOT_SATISFIABLE || last) {
                val headers = response.headers.names().associateWith { response.header(it).orEmpty() }
                result = CastResponse(response.code, headers, response.body.byteStream())
                break
            }
            response.close()
        }
        checkNotNull(result) { "No URL to read" }
    }

    private companion object {
        const val RANGE_NOT_SATISFIABLE = 416
    }
}
