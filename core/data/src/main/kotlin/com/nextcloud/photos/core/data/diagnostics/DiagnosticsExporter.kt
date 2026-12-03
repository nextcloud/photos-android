/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.diagnostics

import android.content.Context
import android.os.Build
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.ServerFeatures
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Clock
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject

/**
 * "Export diagnostics" (SPEC §4.5): a zip with the app log, the detected server features of each account and the app
 * and device versions. No user names, server addresses or credentials: accounts appear as "account 1", "account 2"
 * with a hashed host. The user decides where to send it.
 */
class DiagnosticsExporter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val features: ServerFeaturesRepository,
    private val clock: Clock,
) {
    /** Writes the zip into cache/diagnostics and returns it; older exports are deleted. */
    suspend fun export(appVersion: String): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, DIRECTORY).apply {
            deleteRecursively()
            mkdirs()
        }
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(clock.instant())
        val zip = File(dir, "nextcloud-photos-diagnostics-$stamp.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.entry("about.txt", aboutText(appVersion))
            out.entry("server-features.txt", featuresText())
            PhotosLog.files().forEach { log -> out.entry("logs/${log.name}", log.readText()) }
        }
        zip
    }

    private fun aboutText(appVersion: String) = buildString {
        appendLine("App: Nextcloud Photos $appVersion")
        appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
    }

    private suspend fun featuresText() = buildString {
        accounts.accounts.first().forEachIndexed { index, account ->
            appendLine("Account ${index + 1} (${account.kind}, ${PhotosLog.host(account.serverUrl)})")
            val detected = features.observe(account.id).first()
            appendLine(detected?.let { json.encodeToString(ServerFeatures.serializer(), it) } ?: "not detected yet")
            appendLine()
        }
    }

    private fun ZipOutputStream.entry(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.toByteArray())
        closeEntry()
    }

    private companion object {
        const val DIRECTORY = "diagnostics"
        val json = Json { prettyPrint = true }
    }
}
