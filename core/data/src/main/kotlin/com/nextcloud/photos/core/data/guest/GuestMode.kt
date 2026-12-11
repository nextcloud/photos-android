/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.guest

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.model.AccountId
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/** What a guest may see (as iOS `GuestShow`): the photos of one album or memory, as they were when it started. */
@Serializable
data class GuestShow(
    /** The account the photos belong to ([AccountId.value]). */
    val account: String,
    val kind: Kind,
    val title: String,
    /** Dates or place, shown under the title. */
    val subtitle: String? = null,
    val items: List<Long>,
    /** Epoch milliseconds. */
    val startedAt: Long,
) {
    @Serializable
    enum class Kind { ALBUM, MEMORY }
}

private val Context.guestStore: DataStore<Preferences> by preferencesDataStore(name = "guest_mode")

/**
 * Guest Mode (SPEC §8, as iOS §16.8.3): the app shows nothing but one album or memory until the device owner ends it.
 * It is stored, so an app that is closed and opened again comes back in Guest Mode.
 */
@Singleton
class GuestModeStore internal constructor(private val store: DataStore<Preferences>) : AccountCleanup {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context.guestStore)

    private val json = Json { ignoreUnknownKeys = true }

    val show: Flow<GuestShow?> = store.data.map { preferences ->
        preferences[SHOW]?.let { runCatching { json.decodeFromString<GuestShow>(it) }.getOrNull() }
    }

    suspend fun current(): GuestShow? = show.first()

    /** Starts Guest Mode with [show]; nothing happens for an empty album or memory. */
    suspend fun start(show: GuestShow) {
        if (show.items.isEmpty()) return
        store.edit { it[SHOW] = json.encodeToString(GuestShow.serializer(), show) }
    }

    suspend fun end() {
        store.edit { it.remove(SHOW) }
    }

    /** An account that is removed takes its Guest Mode with it. */
    override suspend fun cleanUp(accountId: AccountId) {
        if (current()?.account == accountId.value) end()
    }

    private companion object {
        val SHOW = stringPreferencesKey("show")
    }
}
