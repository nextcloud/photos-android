/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.diagnostics

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.testing.FakeAccountRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.zip.ZipFile

@RunWith(AndroidJUnit4::class)
class DiagnosticsExporterTest {
    @Test
    fun zipHasLogFeaturesAndNoPersonalData() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        PhotosLog.init(File(context.filesDir, "logs"))
        PhotosLog.i("Test", "something happened")
        val accounts = FakeAccountRepository()
        accounts.add(
            NewAccount.Own("https://cloud.example.com", "alice", "Alice Doe", OwnCredentials("alice", "secret-pw")),
        )
        val features = object : ServerFeaturesRepository {
            override fun observe(id: AccountId): Flow<ServerFeatures?> =
                flowOf(ServerFeatures(serverVersion = "33.0.11"))
            override suspend fun refresh(account: Account, force: Boolean) = Result.success(ServerFeatures("33.0.11"))
        }

        val zip = DiagnosticsExporter(
            context,
            accounts,
            features,
            Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
        ).export("1.2.3")

        ZipFile(zip).use { file ->
            val names = file.entries().toList().map { it.name }
            assertTrue("about.txt" in names)
            assertTrue("server-features.txt" in names)
            assertTrue(names.any { it.startsWith("logs/") })
            val all = file.entries().toList().joinToString("\n") {
                file.getInputStream(it).readBytes().decodeToString()
            }
            assertTrue(all.contains("33.0.11"))
            assertTrue(all.contains("something happened"))
            listOf("example.com", "alice", "Alice", "secret-pw").forEach { assertFalse("leaks $it", all.contains(it)) }
        }
    }
}
