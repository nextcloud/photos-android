/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalResources
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Hands what an add to an album did to [onMessage] (a snackbar), once per add (AL-4). */
@Composable
fun AlbumMessages(onMessage: (String) -> Unit, viewModel: AlbumsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    LaunchedEffect(state.added) {
        val notice = state.added ?: return@LaunchedEffect
        viewModel.addedShown()
        onMessage(addedText(resources, notice))
    }
}

/** "3 items added to Lisbon", "Already in Lisbon", and why shared files were left out. */
internal fun addedText(resources: Resources, notice: AddedNotice): String {
    val (added, notOwn) = notice.result
    val main = when {
        added > 0 -> resources.getQuantityString(R.plurals.albums_added, added, added, notice.album)
        notOwn == 0 -> resources.getString(R.string.albums_already_in, notice.album)
        else -> null
    }
    val shared = notOwn.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.albums_not_own, it, it) }
    return listOfNotNull(main, shared).joinToString(". ")
}
