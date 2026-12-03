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
import okhttp3.OkHttpClient
import okhttp3.Request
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

    /** "admin@10.0.2.2:8089", as the app labels the account. */
    fun label(server: String) = "$USER@" + server.substringAfter("://")
}
