/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.sso

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.android.sso.aidl.NextcloudRequest
import com.nextcloud.android.sso.api.AidlNetworkRequest.PlainHeader
import com.nextcloud.android.sso.api.NextcloudAPI
import com.nextcloud.android.sso.api.Response
import com.nextcloud.android.sso.exceptions.NextcloudHttpRequestFailedException
import com.nextcloud.android.sso.exceptions.NextcloudUnsupportedMethodException
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SsoInterceptorTest {
    // MockK: NextcloudAPI binds to the Files app's service; there is no fake in the SSO library.
    private val api = mockk<NextcloudAPI>()
    private val sent = slot<NextcloudRequest>()
    private val client = OkHttpClient.Builder()
        .addInterceptor(SsoInterceptor({ api }, "https://cloud.example.com/nc"))
        .build()

    @Test
    fun propfindIsForwardedRelativeToTheServerAndAnswers207() {
        every { api.performNetworkRequestV2(capture(sent)) } returns
            Response("<multistatus/>".byteInputStream(), arrayListOf(PlainHeader("Content-Type", "application/xml")))

        val request = Request.Builder()
            .url("https://cloud.example.com/nc/remote.php/dav/files/alice/?a=1&b=2")
            .method("PROPFIND", "<propfind/>".toRequestBody("application/xml".toMediaType()))
            .header("Depth", "1")
            .header("Authorization", "Basic secret")
            .build()
        val response = client.newCall(request).execute()

        assertEquals(207, response.code)
        assertEquals("<multistatus/>", response.body.string())
        with(sent.captured) {
            assertEquals("PROPFIND", method)
            assertEquals("/remote.php/dav/files/alice/", url)
            assertEquals(listOf("1"), header["Depth"])
            assertEquals(null, header["Authorization"])
            assertEquals(mapOf("a" to "1", "b" to "2"), parameterV2.associate { it.key to it.value })
            assertEquals("<propfind/>", bodyAsStream.readBytes().decodeToString())
        }
    }

    @Test
    fun copyPassesDestinationAsSsoParameter() {
        every { api.performNetworkRequestV2(capture(sent)) } returns Response("".byteInputStream(), arrayListOf())
        val request = Request.Builder()
            .url("https://cloud.example.com/nc/remote.php/dav/files/alice/a.jpg")
            .method("COPY", null)
            .header("Destination", "https://cloud.example.com/nc/remote.php/dav/photos/alice/albums/Trip/a.jpg")
            .header("Overwrite", "F")
            .build()

        assertEquals(201, client.newCall(request).execute().code)
        assertEquals(
            "/remote.php/dav/photos/alice/albums/Trip/a.jpg",
            sent.captured.getAdditionalParameter(NextcloudRequest.ADDITIONAL_PARAMETER_MOVE_DESTINATION),
        )
        assertEquals(
            "false",
            sent.captured.getAdditionalParameter(NextcloudRequest.ADDITIONAL_PARAMETER_MOVE_OVERWRITE),
        )
    }

    @Test
    fun httpErrorsKeepTheirStatus() {
        every { api.performNetworkRequestV2(any()) } throws
            NextcloudHttpRequestFailedException(ApplicationProvider.getApplicationContext(), 401, null)
        val response = client.newCall(
            Request.Builder().url("https://cloud.example.com/nc/ocs/v2.php/cloud/user").build(),
        ).execute()
        assertEquals(401, response.code)
    }

    @Test
    fun oldFilesAppIsReported() {
        every { api.performNetworkRequestV2(any()) } throws
            NextcloudUnsupportedMethodException(ApplicationProvider.getApplicationContext())
        val request = Request.Builder()
            .url("https://cloud.example.com/nc/remote.php/dav/")
            .method("SEARCH", "<searchrequest/>".toRequestBody())
            .build()
        assertThrows(SsoUnsupportedMethodException::class.java) { client.newCall(request).execute() }
    }
}
