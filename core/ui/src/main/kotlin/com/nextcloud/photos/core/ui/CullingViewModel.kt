/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import android.view.KeyEvent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.data.tags.CullingException
import com.nextcloud.photos.core.data.tags.CullingRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.CullingCommand
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.CullingMark
import com.nextcloud.photos.core.model.CullingTags
import com.nextcloud.photos.core.network.NetworkException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The short confirmation after a rating or flag ("★★★ 3 stars", "Pick"); [id] tells two equal ones apart, [mark] is
 * the first photo's mark after it (for TalkBack).
 */
data class CullingFeedback(
    val id: Long,
    val command: CullingCommand,
    val count: Int,
    val mark: CullingMark = command.applied(CullingMark.NONE),
)

/** Why a rating could not be given, for the alert. */
sealed interface CullingProblem {
    data object Unavailable : CullingProblem

    data object NeedsConnection : CullingProblem

    data class CannotCreateTags(val names: List<String>) : CullingProblem

    data object Failed : CullingProblem
}

/**
 * Ratings and flags of the account (SPEC §7.8, as iOS `CullingModel` and `GridCullingObserver`).
 *
 * @param available the server keeps them (system tags); without, nothing offers them
 * @param marks every rated or flagged file of the account (small)
 * @param autoAdvance after a key the next photo is selected or shown (on by default, as iOS)
 */
data class CullingUiState(
    val available: Boolean = false,
    val marks: Map<Long, CullingMark> = emptyMap(),
    val feedback: CullingFeedback? = null,
    val problem: CullingProblem? = null,
    val autoAdvance: Boolean = true,
    val canUndo: Boolean = false,
) {
    fun mark(fileId: Long): CullingMark = marks[fileId] ?: CullingMark.NONE
}

/**
 * Gives ratings and flags from a grid or the viewer: optimistic through the outbox, undoable (Ctrl+Z), with a short
 * confirmation where the photo is (as iOS `CullingModel`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CullingViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val repository: CullingRepository,
    features: ServerFeaturesRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(CullingUiState())
    val state: StateFlow<CullingUiState> = _state.asStateFlow()
    private var undo: Pair<List<Long>, Map<Long, CullingMark>>? = null
    private var feedbackId = 0L

    init {
        viewModelScope.launch {
            accounts.currentAccount.flatMapLatest { account ->
                account?.let { repository.marks(it.id) } ?: flowOf(emptyMap())
            }.collect { marks -> _state.update { it.copy(marks = marks) } }
        }
        viewModelScope.launch {
            accounts.currentAccount.flatMapLatest { account ->
                account?.let { features.observe(it.id).map { found -> found?.systemTags == true } } ?: flowOf(false)
            }.collect { available -> _state.update { it.copy(available = available) } }
        }
        viewModelScope.launch {
            settings.settings.map { it.cullingAutoAdvance }
                .collect { advance -> _state.update { it.copy(autoAdvance = advance) } }
        }
    }

    /** Applies [command] to the files (a stack's copies included); the confirmation shows the first one's new mark. */
    fun apply(command: CullingCommand, fileIds: List<Long>) {
        if (fileIds.isEmpty()) return
        _state.update {
            val shown = command.applied(it.mark(fileIds.first()))
            it.copy(feedback = CullingFeedback(++feedbackId, command, fileIds.size, shown))
        }
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            run {
                val before = repository.apply(account, command, fileIds)
                undo = fileIds to before
                _state.update { it.copy(canUndo = true) }
            }
        }
    }

    /** Gives the files back the marks they had before the last command; false when there is nothing to undo. */
    fun undo(): Boolean {
        val (fileIds, before) = undo ?: return false
        undo = null
        _state.update { it.copy(canUndo = false) }
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            run { repository.setMarks(account, before, fileIds) }
        }
        return true
    }

    fun clearFeedback(id: Long) = _state.update { if (it.feedback?.id == id) it.copy(feedback = null) else it }

    fun dismissProblem() = _state.update { it.copy(problem = null) }

    fun setAutoAdvance(enabled: Boolean) {
        viewModelScope.launch { settings.setCullingAutoAdvance(enabled) }
    }

    private suspend fun run(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: CullingException) {
            val problem = when (e.reason) {
                CullingException.Reason.UNAVAILABLE -> CullingProblem.Unavailable
                CullingException.Reason.NEEDS_CONNECTION -> CullingProblem.NeedsConnection
                CullingException.Reason.CANNOT_CREATE_TAGS -> CullingProblem.CannotCreateTags(e.names)
            }
            _state.update { it.copy(problem = problem, feedback = null) }
        } catch (e: NetworkException) {
            PhotosLog.w(TAG, "Rating failed", e)
            _state.update { it.copy(problem = CullingProblem.Failed, feedback = null) }
        }
    }

    private companion object {
        const val TAG = "Culling"
    }
}

/** The rating and flag keys without modifiers, as in Lightroom and Photo Mechanic (SPEC §6.6, as iOS §15.2). */
object CullingKeys {
    val MAP: KeyMap<CullingCommand> = KeyMap(
        listOf(
            KeyBinding<CullingCommand>(CullingCommand.Flag(CullingFlag.PICK), KeyEvent.KEYCODE_P, shift = null),
            KeyBinding<CullingCommand>(CullingCommand.Flag(CullingFlag.REJECT), KeyEvent.KEYCODE_X, shift = null),
            KeyBinding<CullingCommand>(CullingCommand.Flag(CullingFlag.NONE), KeyEvent.KEYCODE_U, shift = null),
        ) + (0..CullingTags.MAX_RATING).flatMap { stars ->
            listOf(
                KeyBinding<CullingCommand>(CullingCommand.Rate(stars), KeyEvent.KEYCODE_0 + stars),
                KeyBinding<CullingCommand>(
                    CullingCommand.Rate(stars),
                    KeyEvent.KEYCODE_NUMPAD_0 + stars,
                    listed = false,
                ),
            )
        },
    )

    /** The command of a key press, or null. */
    fun command(press: KeyPress): CullingCommand? = MAP.command(press)
}
