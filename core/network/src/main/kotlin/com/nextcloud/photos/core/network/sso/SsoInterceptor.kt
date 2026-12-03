/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.sso

import com.nextcloud.android.sso.QueryParam
import com.nextcloud.android.sso.aidl.NextcloudRequest
import com.nextcloud.android.sso.api.NextcloudAPI
import com.nextcloud.android.sso.exceptions.NextcloudHttpRequestFailedException
import com.nextcloud.android.sso.exceptions.NextcloudUnsupportedMethodException
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.io.IOException

/**
 * Sends every OkHttp request through the Nextcloud Files app (Android-SingleSignOn) instead of the network, so
 * android-library's NextcloudClient, Coil and Media3 work unchanged for SSO accounts (SPEC §4.3).
 *
 * The SSO protocol reports no status code for successful requests: multistatus methods get 207, others 200.
 * HTTP errors come back as [NextcloudHttpRequestFailedException] and are turned into responses with their status.
 */
class SsoInterceptor(private val api: () -> NextcloudAPI, private val serverUrl: String) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val ssoRequest = toSsoRequest(request)
        return try {
            val response = api().performNetworkRequestV2(ssoRequest)
            val headers = response.plainHeaders.orEmpty()
            val contentType = headers.firstOrNull { it.name.equals("Content-Type", ignoreCase = true) }?.value
            val builder = Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(successCode(request.method))
                .message("OK")
                .body(response.body.use { it.readBytes() }.toResponseBody(contentType?.toMediaTypeOrNull()))
            headers.forEach { builder.addHeader(it.name, it.value) }
            builder.build()
        } catch (e: NextcloudHttpRequestFailedException) {
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(e.statusCode)
                .message("SSO error")
                .body(ByteArray(0).toResponseBody(null))
                .build()
        } catch (e: NextcloudUnsupportedMethodException) {
            throw SsoUnsupportedMethodException(request.method, e)
        } catch (e: IOException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            throw IOException("SSO request failed: ${e.javaClass.simpleName}", e)
        }
    }

    internal fun toSsoRequest(request: Request): NextcloudRequest {
        val url = request.url
        val base = serverUrl.trimEnd('/')
        val path = url.toString().substringBefore('?').removePrefix(base).ifEmpty { "/" }
        val headers = request.headers.names()
            .filterNot { it.equals("Authorization", ignoreCase = true) || it.equals("Destination", ignoreCase = true) }
            .associateWith { request.headers.values(it) }
        val builder = NextcloudRequest.Builder()
            .setMethod(request.method)
            .setUrl(path)
            .setHeader(headers)
            .setParameter(
                url.queryParameterNames.flatMap { name ->
                    url.queryParameterValues(name).map { QueryParam(name, it) }
                },
            )
        request.body?.let { body ->
            val buffer = Buffer().also { body.writeTo(it) }
            builder.setRequestBodyAsStream(buffer.inputStream())
        }
        request.header("Destination")?.let {
            builder.setAdditionalParameter(
                NextcloudRequest.ADDITIONAL_PARAMETER_MOVE_DESTINATION,
                it.removePrefix(base),
            )
        }
        request.header("Overwrite")?.let {
            builder.setAdditionalParameter(NextcloudRequest.ADDITIONAL_PARAMETER_MOVE_OVERWRITE, (it == "T").toString())
        }
        return builder.build()
    }

    private fun successCode(method: String): Int = when (method.uppercase()) {
        "PROPFIND", "SEARCH", "REPORT", "PROPPATCH" -> MULTI_STATUS
        "MKCOL", "PUT", "COPY", "MOVE" -> CREATED
        else -> OK
    }

    private companion object {
        const val OK = 200
        const val CREATED = 201
        const val MULTI_STATUS = 207
    }
}

/** The installed Files app is too old to forward this method (SEARCH, PROPPATCH, REPORT, COPY need android#18196). */
class SsoUnsupportedMethodException(method: String, cause: Throwable) :
    IOException("The Nextcloud Files app cannot forward $method", cause)
