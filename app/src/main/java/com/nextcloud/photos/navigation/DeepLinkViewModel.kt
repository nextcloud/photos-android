/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.domain.links.DeepLink
import com.nextcloud.photos.core.domain.links.DeepLinks
import com.nextcloud.photos.core.domain.links.IncomingLink
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Where a link leads in the account shown (SPEC §4.6). */
sealed interface LinkTarget {
    /** The app as it is: the Library. */
    data object Home : LinkTarget

    /** A photo of the library in the viewer. */
    data class Photo(val fileId: Long) : LinkTarget

    /** An album in Collections, by its local id. */
    data class Album(val id: Long) : LinkTarget

    /** A memory's screen (ME-4). */
    data class Memory(val id: String) : LinkTarget

    /** All memories, On this day first (ME-1). */
    data object OnThisDay : LinkTarget

    /** The Search tab. */
    data object Search : LinkTarget

    /** A place's photos in Collections (MP-2), by the place's name. */
    data class Place(val name: String) : LinkTarget
}

/** A question before a link opens (as iOS): another account's link, or one of an account that is not here. */
sealed interface LinkPrompt {
    data class SwitchAccount(val account: Account, val link: DeepLink) : LinkPrompt

    data class UnknownAccount(val label: String) : LinkPrompt
}

/**
 * Opens `nc-photos://` links (SPEC §4.6) from widgets, notifications and other apps: a link of the account shown opens
 * at once, one of another logged-in account after the user agreed to switch, and one of an account that is not
 * logged in here is explained. People are not in the app yet; their links open the app.
 */
@HiltViewModel
class DeepLinkViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val library: LibraryRepository,
    private val albums: AlbumRepository,
) : ViewModel() {
    private val _target = MutableStateFlow<LinkTarget?>(null)

    /** Where to go; [consumed] once the navigation went there. */
    val target: StateFlow<LinkTarget?> = _target.asStateFlow()

    private val _prompt = MutableStateFlow<LinkPrompt?>(null)
    val prompt: StateFlow<LinkPrompt?> = _prompt.asStateFlow()

    fun open(url: String) {
        viewModelScope.launch {
            val all = accounts.accounts.first()
            val current = accounts.currentAccount.first() ?: return@launch
            when (val incoming = DeepLinks.resolve(url, all, current.id)) {
                null -> PhotosLog.w(TAG, "Link not understood")

                is IncomingLink.Open -> _target.value = target(current, incoming.link)

                is IncomingLink.SwitchAccount -> all.find { it.id == incoming.account }?.let { account ->
                    _prompt.value = LinkPrompt.SwitchAccount(account, incoming.link)
                }

                is IncomingLink.UnknownAccount -> _prompt.value = LinkPrompt.UnknownAccount(incoming.label)
            }
        }
    }

    /** "Switch": the link's account becomes the one shown, then the link opens in it. */
    fun confirmSwitch() {
        val prompt = _prompt.value as? LinkPrompt.SwitchAccount ?: return
        _prompt.value = null
        viewModelScope.launch {
            accounts.setCurrent(prompt.account.id)
            val account = accounts.currentAccount.filter { it?.id == prompt.account.id }.first() ?: return@launch
            _target.value = target(account, prompt.link)
        }
    }

    fun dismissPrompt() {
        _prompt.value = null
    }

    fun consumed() {
        _target.value = null
    }

    private suspend fun target(account: Account, link: DeepLink): LinkTarget = when (link) {
        is DeepLink.Photo ->
            if (library.mayOpen(account.id, link.fileId)) LinkTarget.Photo(link.fileId) else LinkTarget.Home

        is DeepLink.Album -> albumId(account.id, link)?.let(LinkTarget::Album) ?: LinkTarget.Home

        is DeepLink.Memory -> LinkTarget.Memory(link.id)

        // Memories are those of today; another day's link shows today's On this day.
        is DeepLink.OnThisDay -> LinkTarget.OnThisDay

        is DeepLink.Search -> LinkTarget.Search

        // A place is its name (as iOS); its grid comes from the index, also for a name the server no longer lists.
        is DeepLink.Place -> LinkTarget.Place(link.id)

        DeepLink.Library, is DeepLink.Person -> LinkTarget.Home
    }

    private suspend fun albumId(account: AccountId, link: DeepLink.Album): Long? =
        albums.albums(account).first().firstOrNull { it.name == link.name && it.sharedWithMe == link.shared }?.id

    private companion object {
        const val TAG = "DeepLinks"
    }
}
