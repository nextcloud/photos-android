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
import com.nextcloud.photos.core.data.editing.EditLooks
import com.nextcloud.photos.core.data.editing.EditPresetLibrary
import com.nextcloud.photos.core.data.editing.StoredEdit
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.domain.editing.EditPreset
import com.nextcloud.photos.core.editing.EditMasks
import com.nextcloud.photos.core.editing.EditedFileSaver
import com.nextcloud.photos.core.editing.EditorSettings
import com.nextcloud.photos.core.editing.SaveProblem
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaItem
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
@Suppress("TooManyFunctions") // one per action of the editor
class EditorViewModel @AssistedInject constructor(
    @Assisted private val fileId: Long,
    private val accounts: AccountRepository,
    private val library: LibraryRepository,
    private val edits: EditLibrary,
    private val presets: EditPresetLibrary,
    private val looks: EditLooks,
    private val saver: EditedFileSaver,
    private val settings: EditorSettings,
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
        viewModelScope.launch { looks.clipboard.collect { look -> _state.update { it.copy(copiedLook = look) } } }
        viewModelScope.launch {
            val current = accounts.currentAccount.first()
            val item = current?.let { library.item(it.id, fileId).first() }
            // Every photo, also one shared with the user: its edit is a recipe in the user's own folder, the user's
            // view of it (as iOS). Videos are trimmed, not edited.
            val editable = item != null && item.kind == MediaKind.IMAGE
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
                    selectedMask = if (saved?.edits?.masks.isNullOrEmpty()) null else 0,
                    maskTargets = EditMasks.targets,
                    newerFormat = (stored as? StoredEdit.NewerFormat)?.version,
                    applyToFile = settings.applyToFile,
                    overwriteProblem = saver.overwriteProblem(item),
                )
            }
            launch {
                val kept = saver.hasKeptOriginal(current, item)
                _state.update { it.copy(keptOriginal = kept) }
            }
            // The user's presets, also those made on their other devices (the editor syncs them when it opens).
            presets.start(current, force = true)
            presets.presets(current.id).collect { list -> _state.update { it.copy(userPresets = list) } }
        }
    }

    /** Any change of the edit or the tools (see [EditorUiState]); a change of the edit is a step to undo. */
    fun update(change: (EditorUiState) -> EditorUiState) = _state.update { it.then(change = change) }

    /** A change while a slider moves or a frame or point is dragged: the drag is one step to undo. */
    fun drag(change: (EditorUiState) -> EditorUiState) = _state.update { it.then(continuous = true, change) }

    fun endDrag() = _state.update { it.endDrag() }

    fun undo() = _state.update { it.undo() }

    /** "Copy Edits": the look of this edit, for Paste Edits on other photos (one clipboard for the app). */
    fun copyEdits() = looks.copy(_state.value.recipe(clock.instant()))

    /** "Paste Edits": the copied look replaces this edit's; crop, turns and removed objects stay (one step). */
    fun pasteEdits() {
        val look = _state.value.copiedLook ?: return
        update { it.withLook(look) }
    }

    fun redo() = _state.update { it.redo() }

    /**
     * Stores the edit (or, when it changes nothing, reverts) and closes; with "Apply Edits to the File" on, writes it
     * into the file instead (as iOS `done()`).
     */
    fun save() {
        val current = account ?: return
        val state = _state.value
        if (state.writesFile) {
            overwrite()
            return
        }
        if (!state.changed && state.newerFormat == null) {
            _state.update { it.copy(closed = true) }
            return
        }
        viewModelScope.launch {
            edits.save(current, fileId, state.recipe(clock.instant()))
            _state.update { it.copy(closed = true) }
        }
    }

    /** Keeps the current look as a preset named [name], on all the user's devices (as iOS `savePreset`). */
    fun savePreset(name: String) {
        val current = account ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val preset = EditPreset.create(trimmed, _state.value.recipe(clock.instant()), clock.instant())
        viewModelScope.launch { presets.save(current, preset) }
    }

    /** Removes one of the user's presets, also on their other devices. */
    fun deletePreset(preset: EditPreset) {
        val current = account ?: return
        if (preset.isBuiltIn) return
        viewModelScope.launch { presets.delete(current, preset.id) }
    }

    /** "Overwrite Original": the edit rendered into the file; the original stays as a named version. */
    fun overwrite() = work(EditorWork.SAVING) { current, item -> saver.overwrite(current, item, _state.value.edits) }

    /** "Save as Copy": the edit rendered into `<name> (edited).jpg` next to the photo; the photo stays as it is. */
    fun saveCopy() = work(EditorWork.SAVING) { current, item -> saver.saveCopy(current, item, _state.value.edits) }

    /** "Restore Original": the kept original becomes the file again. */
    fun restoreOriginal() = work(EditorWork.RESTORING) { current, item -> saver.restoreOriginal(current, item) }

    /** "Apply Edits to the File" on or off, kept for the next edits (as iOS, a setting of the device). */
    fun setApplyToFile(on: Boolean) {
        settings.applyToFile = on
        _state.update { it.copy(applyToFile = on) }
    }

    fun dismissProblem() = _state.update { it.copy(problem = null) }

    private fun work(kind: EditorWork, block: suspend (Account, MediaItem) -> SaveProblem?) {
        val current = account ?: return
        val item = _state.value.item ?: return
        if (_state.value.working != null) return
        _state.update { it.copy(working = kind) }
        viewModelScope.launch {
            val problem = block(current, item)
            _state.update { it.copy(working = null, problem = problem, closed = problem == null) }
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
