/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.sharing

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.domain.sharing.PartnerShares
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.PartnerFolder
import com.nextcloud.photos.core.model.PartnerSettings
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.ReceivedShare
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.network.ReceivedShareService
import com.nextcloud.photos.core.network.folders.FolderService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.partnerStore: DataStore<Preferences> by preferencesDataStore(name = "partner_sharing")

/**
 * The partner folders of each account and whether their photos show in the Library (SH-8, as iOS `PartnerSettings`),
 * on this device; the server and the web app's timeline folders are not changed.
 */
@Singleton
class PartnerFolders internal constructor(private val store: DataStore<Preferences>) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context.partnerStore)

    private val json = Json { ignoreUnknownKeys = true }

    private fun key(account: AccountId) = stringPreferencesKey("settings-${account.value}")

    fun settings(account: AccountId): Flow<PartnerSettings> = store.data.map { preferences ->
        preferences[key(account)]?.let { runCatching { json.decodeFromString<PartnerSettings>(it) }.getOrNull() }
            ?: PartnerSettings()
    }.distinctUntilChanged()

    suspend fun update(account: AccountId, change: (PartnerSettings) -> PartnerSettings) {
        store.edit { preferences ->
            val current = preferences[key(account)]
                ?.let { runCatching { json.decodeFromString<PartnerSettings>(it) }.getOrNull() }
                ?: PartnerSettings()
            preferences[key(account)] = json.encodeToString(change(current))
        }
    }

    /** Forgets an account's partner folders (logout, removal). */
    suspend fun forget(account: AccountId) {
        store.edit { it.remove(key(account)) }
    }
}

/**
 * Partner sharing (SH-8, as iOS `PartnerTimelineModel`): folders other people shared with the user, picked in
 * Settings, are synced with the timeline folders and their photos marked in the Library (or hidden there).
 */
@Singleton
class PartnerSharing @Inject constructor(
    private val folders: PartnerFolders,
    private val shares: ReceivedShareService,
    private val credentials: AccountCredentialsProvider,
    private val sync: LibrarySync,
    private val features: ServerFeaturesRepository,
    private val folderService: FolderService,
) {
    /** Syncs started here outlive the screen that asked for them. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun settings(account: AccountId): Flow<PartnerSettings> = folders.settings(account)

    /** Folders shared with the user that can be added (people, groups and Teams of this server). */
    suspend fun candidates(account: Account): List<ReceivedShare> =
        PartnerShares.folderShares(shares.sharedWithMe(credentials.credentials(account)))

    /** Adds a received folder to the Library or removes it; the next sync reads its photos or drops them. */
    suspend fun setIncluded(account: Account, share: ReceivedShare, included: Boolean) = apply(account) { current ->
        val others = current.filter { it.path != share.path }
        if (included) others + PartnerShares.folder(share) else others
    }

    /** Removes a partner folder that is no longer shared (or was moved). */
    suspend fun remove(account: Account, folder: PartnerFolder) = apply(account) { current ->
        current.filter { it.path != folder.path }
    }

    /** Shows or hides partner photos in the Library (they stay indexed). */
    suspend fun setShownInLibrary(account: AccountId, shown: Boolean) =
        folders.update(account) { it.copy(showInLibrary = shown) }

    /**
     * "Share my photos with a partner…" (as iOS): the user's upload folder with its file id, for "Share via Nextcloud"
     * (SH-7); null when it cannot be found (the root, or a folder without photos the Photos app lists).
     */
    suspend fun ownPhotoFolder(account: Account): Pair<Long, String>? {
        val folder = (features.observeCurrent(account)?.photos ?: PhotosConfig()).uploadFolder.trimEnd('/')
        if (folder.isEmpty()) return null
        val parent = folder.substringBeforeLast('/').ifEmpty { "/" }
        return folderService.content(credentials.credentials(account), parent, shared = false).subfolders
            .firstOrNull { it.path.trimEnd('/') == folder }
            ?.let { it.fileId to it.name }
    }

    /** The Library's [timeline] with partner photos marked, or without them while they are hidden. */
    fun applyTo(account: AccountId, timeline: Flow<List<TimelineEntry>>): Flow<List<TimelineEntry>> =
        combine(timeline, folders.settings(account)) { entries, settings -> PartnerShares.apply(entries, settings) }

    private suspend fun apply(account: Account, change: (List<PartnerFolder>) -> List<PartnerFolder>) {
        val before = folders.settings(account.id).first().folders
        folders.update(account.id) { it.copy(folders = change(it.folders)) }
        if (folders.settings(account.id).first().folders.map { it.path }.toSet() != before.map { it.path }.toSet()) {
            // Only that folder is read (a new root), or its photos leave the index (a root that left). Not tied to
            // the screen: leaving Settings must not cancel it.
            scope.launch { sync.sync(account, SyncReason.LAUNCH) }
        }
    }
}
