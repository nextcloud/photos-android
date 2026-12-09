/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.shortcuts

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nextcloud.photos.core.domain.shortcuts.RecentAlbum
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** "shortcuts" preferences, outside Android backup (data_extraction_rules.xml keeps only "settings"). */
private val Context.shortcutStore: DataStore<Preferences> by preferencesDataStore(name = "shortcuts")

/** The most recently opened albums for the launcher (SPEC §7.23), newest first. */
interface RecentAlbumStore {
    val recents: Flow<List<RecentAlbum>>

    suspend fun update(change: (List<RecentAlbum>) -> List<RecentAlbum>)
}

/** Kept as account and local id per line. */
@Singleton
class DataStoreRecentAlbumStore @Inject constructor(@param:ApplicationContext private val context: Context) :
    RecentAlbumStore {
    override val recents: Flow<List<RecentAlbum>> =
        context.shortcutStore.data.map { decode(it[KEY].orEmpty()) }.distinctUntilChanged()

    override suspend fun update(change: (List<RecentAlbum>) -> List<RecentAlbum>) {
        context.shortcutStore.edit { it[KEY] = encode(change(decode(it[KEY].orEmpty()))) }
    }

    private fun encode(recents: List<RecentAlbum>) = recents.joinToString("\n") { "${it.account}\t${it.albumId}" }

    private fun decode(value: String): List<RecentAlbum> = value.lineSequence().mapNotNull { line ->
        val account = line.substringBefore('\t', "")
        val id = line.substringAfter('\t', "").toLongOrNull()
        if (account.isEmpty() || id == null) null else RecentAlbum(account, id)
    }.toList()

    private companion object {
        val KEY = stringPreferencesKey("recent_albums")
    }
}
