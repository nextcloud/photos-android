/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.tags

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.tags.TagRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Tag
import com.nextcloud.photos.core.model.TagMark
import com.nextcloud.photos.core.model.Tags
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The tag picker (SPEC §7.10, TG-2) for some photos. */
data class TagPickerUiState(
    /** False while the tags and the photos' tags are read. */
    val loaded: Boolean = false,
    /** The tags it offers (visible, user-assignable ones), by name. */
    val tags: List<Tag> = emptyList(),
    /** On how many of the photos that can change each tag is, by tag id. */
    val counts: Map<Long, Int> = emptyMap(),
    /** The photos whose tags change: the user's own files they may change. */
    val editable: Int = 0,
    /** Photos the picker was opened for whose tags the user can't change (read-only shares, others' photos). */
    val readOnly: Int = 0,
    /** The tags come from the device: the server could not be reached. New tags need it. */
    val offline: Boolean = false,
    val query: String = "",
    val creating: Boolean = false,
    /** Creating the last tag failed. */
    val createFailed: Boolean = false,
) {
    /** The tags that match [query]. */
    val shown: List<Tag> get() = Tags.filter(tags, query)

    /** "Create “query”" is offered: a name no tag has yet. */
    val canCreate: Boolean get() = !offline && editable > 0 && Tags.name(query) != null &&
        Tags.named(tags, query) == null

    fun mark(tag: Tag): TagMark = TagMark.of(counts[tag.id] ?: 0, editable.coerceAtLeast(1))

    /** A row can be tapped: the user may give the tag and some photos can change. */
    fun canChange(tag: Tag): Boolean = tag.editable && editable > 0
}

/**
 * Gives and takes tags for some photos (TG-2, as iOS `TagEditorSheet`): the tags the user may give, with whether each
 * is on all, some or none of the photos; a tap gives it to all or, when all have it, takes it from all. Changes go
 * through the outbox and work offline; a new tag needs the server.
 */
@HiltViewModel
class TagPickerViewModel @Inject constructor(
    accounts: AccountRepository,
    private val library: LibraryRepository,
    private val tags: TagRepository,
) : ViewModel() {
    private val account = accounts.currentAccount
    private val ui = MutableStateFlow(TagPickerUiState())
    val state: StateFlow<TagPickerUiState> = ui.asStateFlow()

    private var editableIds: List<Long> = emptyList()
    private var loading: Job? = null

    /**
     * Opens the picker for [ids] (stacks with all their copies); each opening reads the tags again, as they may have
     * changed elsewhere.
     */
    fun setFiles(ids: List<Long>) {
        loading?.cancel()
        editableIds = emptyList()
        ui.value = TagPickerUiState()
        loading = viewModelScope.launch {
            val current = account.first() ?: return@launch
            val items = library.items(current.id, ids)
            editableIds = items.filter(Tags::canTag).map { it.fileId }
            val picker = tags.pickerTags(current)
            // Read-only photos still show their tags, without changes.
            val counts = tags.counts(current, editableIds.ifEmpty { items.map { it.fileId } })
            ui.update {
                it.copy(
                    loaded = true,
                    tags = picker.tags,
                    counts = counts,
                    editable = editableIds.size,
                    readOnly = items.size - editableIds.size,
                    offline = picker.offline,
                )
            }
        }
    }

    fun setQuery(text: String) {
        ui.update { it.copy(query = text, createFailed = false) }
    }

    /** Gives the tag to all photos, or takes it from all when all have it. */
    fun toggle(tag: Tag) {
        val current = ui.value
        if (!current.canChange(tag)) return
        val assign = current.mark(tag).assignsOnTap
        ui.update { it.copy(counts = it.counts + (tag.id to if (assign) editableIds.size else 0)) }
        viewModelScope.launch {
            val account = account.first() ?: return@launch
            tags.setTag(account.id, editableIds, tag, assign)
        }
    }

    /** Creates a tag named [ui]'s query (or uses one of that name) and gives it to the photos. */
    fun create() {
        val current = ui.value
        val name = Tags.name(current.query) ?: return
        Tags.named(current.tags, name)?.let { existing ->
            ui.update { it.copy(query = "") }
            if (current.mark(existing) != TagMark.ALL) toggle(existing)
            return
        }
        if (!current.canCreate || current.creating) return
        ui.update { it.copy(creating = true, createFailed = false) }
        viewModelScope.launch {
            val account = account.first() ?: return@launch
            val tag = try {
                tags.create(account, name)
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                PhotosLog.w(TAG, "Tag not created", e)
                ui.update { it.copy(creating = false, createFailed = true) }
                return@launch
            }
            ui.update { state ->
                val list = (state.tags.filterNot { it.id == tag.id } + tag)
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                state.copy(tags = list, creating = false, query = "")
            }
            if (ui.value.mark(tag) != TagMark.ALL) toggle(tag)
        }
    }

    private companion object {
        const val TAG = "TagPicker"
    }
}
