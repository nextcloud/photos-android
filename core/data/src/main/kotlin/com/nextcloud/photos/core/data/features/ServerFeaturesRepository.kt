/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.features

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.database.accounts.AccountDao
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.model.isDemo
import com.nextcloud.photos.core.network.features.FeatureService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.time.Clock
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

/** Detected [ServerFeatures] per account (SPEC §5.2): at login, at app start when older than an hour, and on demand. */
interface ServerFeaturesRepository {
    fun observe(id: AccountId): Flow<ServerFeatures?>

    /** Detects again when [force] or when the stored result is older than an hour; failures keep the old result. */
    suspend fun refresh(account: Account, force: Boolean = false): Result<ServerFeatures>

    /** The stored features, without network. */
    suspend fun observeCurrent(account: Account): ServerFeatures? = observe(account.id).first()
}

@Singleton
class DefaultServerFeaturesRepository @Inject constructor(
    private val dao: AccountDao,
    private val accounts: AccountRepository,
    private val credentials: AccountCredentialsProvider,
    private val featureService: FeatureService,
    private val clock: Clock,
) : ServerFeaturesRepository {

    override fun observe(id: AccountId): Flow<ServerFeatures?> = accounts.accounts
        .map { dao.get(id.value)?.serverFeatures?.let(::decode) }
        .distinctUntilChanged()

    override suspend fun refresh(account: Account, force: Boolean): Result<ServerFeatures> {
        val row = dao.get(account.id.value)
        val stored = row?.serverFeatures?.let(::decode)
        val checkedAt = row?.featuresCheckedAt ?: 0L
        if (!force && stored != null && clock.millis() - checkedAt < MAX_AGE.toMillis()) return Result.success(stored)
        // The benchmarks' synthetic library has no server to ask (SPEC §13).
        if (account.isDemo) {
            return stored?.let { Result.success(it) } ?: Result.failure(IllegalStateException("Demo account"))
        }
        return runCatching {
            val features = featureService.detect(credentials.credentials(account))
            dao.updateServerFeatures(
                account.id.value,
                json.encodeToString(ServerFeatures.serializer(), features),
                clock.millis(),
            )
            features
        }
    }

    private fun decode(value: String): ServerFeatures? =
        runCatching { json.decodeFromString(ServerFeatures.serializer(), value) }.getOrNull()

    private companion object {
        val MAX_AGE: Duration = Duration.ofHours(1)
        val json = Json { ignoreUnknownKeys = true }
    }
}
