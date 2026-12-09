/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.editing.EditLibrary
import com.nextcloud.photos.core.data.editing.StoredEdit
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaKind
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock

/**
 * The photo editor (SPEC §7.16): non-destructive, the edit is saved as the photo's recipe in the iOS format and shown
 * by every view; Revert removes it.
 */
@HiltViewModel(assistedFactory = EditorViewModel.Factory::class)
class EditorViewModel @AssistedInject constructor(
    @Assisted private val fileId: Long,
    private val accounts: AccountRepository,
    private val library: LibraryRepository,
    private val edits: EditLibrary,
    private val clock: Clock,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(fileId: Long): EditorViewModel
    }

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()
    private var account: Account? = null

    init {
        viewModelScope.launch {
            val current = accounts.currentAccount.first()
            val item = current?.let { library.item(it.id, fileId).first() }
            // Only the user's own photos are edited (videos are trimmed, not edited).
            val editable = item != null && item.kind == MediaKind.IMAGE && item.isInOwnFiles
            if (current == null || item == null || !editable) {
                _state.update { it.copy(loaded = true, closed = true) }
                return@launch
            }
            account = current
            val stored = edits.stored(current.id, fileId)
            val saved = (stored as? StoredEdit.Recipe)?.recipe
            _state.update {
                it.copy(
                    loaded = true,
                    item = item,
                    saved = saved,
                    edits = saved?.edits ?: it.edits,
                    newerFormat = (stored as? StoredEdit.NewerFormat)?.version,
                )
            }
        }
    }

    /** Any change of the edit or the tools (see [EditorUiState]). */
    fun update(change: (EditorUiState) -> EditorUiState) = _state.update(change)

    /** Stores the edit (or, when it changes nothing, reverts) and closes. */
    fun save() {
        val current = account ?: return
        val state = _state.value
        if (!state.changed && state.newerFormat == null) {
            _state.update { it.copy(closed = true) }
            return
        }
        viewModelScope.launch {
            edits.save(current, fileId, state.recipe(clock.instant()))
            _state.update { it.copy(closed = true) }
        }
    }

    /** Back to the original, here and on the user's other devices. */
    fun revert() {
        val current = account ?: return
        viewModelScope.launch {
            edits.revert(current, fileId)
            _state.update { it.copy(closed = true) }
        }
    }
}
