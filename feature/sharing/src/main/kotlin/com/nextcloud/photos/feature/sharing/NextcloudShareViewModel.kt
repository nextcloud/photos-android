/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.sharing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.android.common.ui.network.http.NextcloudHttpClient
import com.nextcloud.android.common.ui.share.repository.ShareRemoteRepository
import com.nextcloud.android.common.ui.share.repository.ShareRepository
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.domain.sharing.AlbumSharingRules
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NextcloudClientFactory
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What "Share via Nextcloud" shows around the android-common share screen (SPEC §7.6 SH-7). */
data class NextcloudShareUiState(
    val status: Status = Status.LOADING,
    /** The file's name, under the title. */
    val name: String = "",
    val sourceId: String = "",
    val internalLink: String = "",
    /** Public links and email: not when the device's management turned off external sharing (SPEC §5.1). */
    val allowLinks: Boolean = true,
    /** The server is reached over http: links can be read on the way. */
    val unencrypted: Boolean = false,
) {
    enum class Status {
        LOADING,
        READY,

        /** The server has no Sharing API (Nextcloud before 36), or there is no account. */
        UNAVAILABLE,
    }
}

/**
 * "Share via Nextcloud" for one photo or video (SH-7): people, groups, teams, email and public links with the server's
 * properties (password, expiry, hide download, label, note) through the Sharing app's API, in the android-common
 * share screen. The screen talks to the server itself through [repository], with the account's own HTTP client.
 */
@HiltViewModel(assistedFactory = NextcloudShareViewModel.Factory::class)
class NextcloudShareViewModel @AssistedInject constructor(
    @Assisted private val fileId: Long,
    @Assisted private val knownName: String?,
    private val accounts: AccountRepository,
    private val credentials: AccountCredentialsProvider,
    private val clients: NextcloudClientFactory,
    private val library: LibraryRepository,
    private val features: ServerFeaturesRepository,
    private val managed: ManagedConfigurationRepository,
) : ViewModel() {
    private val ui = MutableStateFlow(NextcloudShareUiState())
    val state: StateFlow<NextcloudShareUiState> = ui.asStateFlow()

    /** The share screen's connection to the server, once [state] is ready. */
    var repository: ShareRepository? = null
        private set

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val account = accounts.currentAccount.first()
        val sharingApi = account?.let { features.observe(it.id).first()?.sharingApi } == true
        if (account == null || !sharingApi) {
            ui.update { it.copy(status = NextcloudShareUiState.Status.UNAVAILABLE) }
            return
        }
        val client = try {
            credentials.credentials(account)
        } catch (e: NetworkException) {
            PhotosLog.w(TAG, "No credentials for sharing", e)
            ui.update { it.copy(status = NextcloudShareUiState.Status.UNAVAILABLE) }
            return
        }
        repository = withContext(Dispatchers.IO) {
            ShareRemoteRepository(
                NextcloudHttpClient.create(ShareTarget.serverCredentials(client), clients.okHttpClient(client)),
            )
        }
        // A folder (FS-1) is not in the index; its name comes with it.
        val name = knownName ?: library.items(account.id, listOf(fileId)).firstOrNull()?.name.orEmpty()
        val allowLinks = !managed.configuration.first().disableExternalSharing
        ui.update {
            it.copy(
                status = NextcloudShareUiState.Status.READY,
                name = name,
                sourceId = ShareTarget.sourceId(fileId),
                internalLink = ShareTarget.internalLink(account.serverUrl, fileId),
                allowLinks = allowLinks,
                unencrypted = AlbumSharingRules.isUnencrypted(account.serverUrl),
            )
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(fileId: Long, name: String?): NextcloudShareViewModel
    }

    private companion object {
        const val TAG = "NextcloudShare"
    }
}
