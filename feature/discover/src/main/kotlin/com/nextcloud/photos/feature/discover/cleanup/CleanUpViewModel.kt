/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.cleanup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.backup.DeviceSpace
import com.nextcloud.photos.core.backup.DeviceSpaceSource
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.cleanup.CleanupRepository
import com.nextcloud.photos.core.data.cleanup.DuplicateSet
import com.nextcloud.photos.core.data.cleanup.SimilarComparison
import com.nextcloud.photos.core.data.cleanup.SimilarCounts
import com.nextcloud.photos.core.data.cleanup.SimilarProgress
import com.nextcloud.photos.core.data.cleanup.SimilarScheduler
import com.nextcloud.photos.core.data.cleanup.SimilarShotSet
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.data.outbox.PendingDelete
import com.nextcloud.photos.core.domain.cleanup.Cleanup
import com.nextcloud.photos.core.domain.cleanup.CleanupTotals
import com.nextcloud.photos.core.domain.cleanup.Duplicates
import com.nextcloud.photos.core.model.MediaItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The sections of Clean up that open a screen to review and delete (SPEC §7.15, as iOS §19.3). */
enum class CleanUpSection {
    DUPLICATES,

    /** Series of similar shots, with the best shot of each. */
    SIMILAR_SHOTS,
    LARGE_VIDEOS,

    /** Screenshots and screen recordings. */
    SCREENSHOTS,
    ;

    /** The categories of `Cleanup` a section lists; none for the duplicates and similar shots. */
    val categories: List<Cleanup.Category>
        get() = when (this) {
            DUPLICATES, SIMILAR_SHOTS -> emptyList()
            LARGE_VIDEOS -> listOf(Cleanup.Category.LARGE_VIDEOS)
            SCREENSHOTS -> listOf(Cleanup.Category.SCREENSHOTS, Cleanup.Category.SCREEN_RECORDINGS)
        }
}

/** A set of identical copies with the copy that stays: the suggested one, or the one the user chose. */
data class DuplicateReview(val set: DuplicateSet, val keptId: Long, val userChose: Boolean) {
    val copies: List<MediaItem> get() = set.group.items

    /** The copies a delete removes: all but the kept one, as far as the user may delete them. */
    val deletable: List<MediaItem> get() = Duplicates.deletable(set.group, keptId)
    val freeableBytes: Long get() = deletable.sumOf { it.size }
}

/**
 * A series of similar shots with the shot that stays: the best shot, or the one the user chose. A shot is the files
 * that make it up (a HEIC and its JPEG); it is kept or deleted as a whole.
 */
data class SimilarReview(val set: SimilarShotSet, val keptShot: Long, val userChose: Boolean) {
    val shots: List<List<MediaItem>> get() = set.shots

    /** The file a shot is shown by: the best shot's chosen file, else its first. */
    fun shown(shot: List<MediaItem>): MediaItem = shot.firstOrNull { it.fileId == set.group.best } ?: shot.first()

    fun isKept(shot: List<MediaItem>): Boolean = shot.first().fileId == keptShot

    /** The files a delete removes: those of the other shots, as far as the user may delete them. */
    val deletable: List<MediaItem>
        get() = shots.filterNot { isKept(it) }.flatten().filter { Cleanup.canDelete(it) }
    val freeableBytes: Long get() = deletable.sumOf { it.size }
}

/**
 * How far this device compared the photos for similar shots, and the comparison running now; [off] while "Find
 * similar photos" is off (nothing is compared then).
 */
data class SimilarStatus(
    val counts: SimilarCounts? = null,
    val running: SimilarProgress? = null,
    val off: Boolean = false,
) {
    /** Every photo that can be compared was compared. */
    val complete: Boolean get() = counts?.complete == true
}

/**
 * A delete waiting for the user's confirmation; [albums] are own albums only a deleted copy is in. [keep] is set when
 * the kept copy can go into those albums first (the user's own file, as iOS `DuplicateAlbumNote.canKeepMemberships`);
 * [keptShared] when it can't because it is shared with the user.
 */
data class CleanUpDelete(
    val items: List<MediaItem>,
    val albums: List<String> = emptyList(),
    val keep: KeepInAlbums? = null,
    val keptShared: Boolean = false,
) {
    val bytes: Long get() = items.sumOf { it.size }
}

/** "Keep in albums": [keptId] goes into [albumIds] before the copies are deleted (SPEC §7.15). */
data class KeepInAlbums(val keptId: Long, val albumIds: List<Long>)

/** A delete that was sent to the outbox, for the snackbar with Undo. */
data class CleanUpDeleted(val count: Int, val pending: PendingDelete)

/** Everything a Clean up screen can do; the defaults do nothing (previews and screenshot tests). */
data class CleanUpActions(
    val onOpenSection: (CleanUpSection) -> Unit = {},
    val onKeep: (setId: String, fileId: Long) -> Unit = { _, _ -> },
    val onDeleteCopies: (setId: String) -> Unit = {},
    val onKeepShot: (setId: Long, shotId: Long) -> Unit = { _, _ -> },
    val onDeleteShots: (setId: Long) -> Unit = {},
    val onCompareNow: () -> Unit = {},
    /** Turns "Find similar photos" on again (the same setting as Settings › Search). */
    val onTurnOnSimilar: () -> Unit = {},
    /** "Free up space on this phone": free-up where it can run ([DeviceSpace.canFreeUp]), else Backup. */
    val onOpenFreeUp: (canFreeUp: Boolean) -> Unit = {},
    val onToggle: (fileId: Long) -> Unit = {},
    val onToggleAll: (CleanUpSection) -> Unit = {},
    val onClearSelection: () -> Unit = {},
    val onDeleteSelection: (CleanUpSection) -> Unit = {},
    val onConfirmDelete: () -> Unit = {},
    /** Duplicates: the kept copy goes into the albums the deleted copies leave, then they are deleted. */
    val onConfirmDeleteKeepingAlbums: () -> Unit = {},
    val onDismissConfirm: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onDeletedShown: () -> Unit = {},
)

data class CleanUpUiState(
    /** Null while the index is being looked through ("Looking…"). */
    val duplicates: List<DuplicateReview>? = null,
    val candidates: List<Cleanup.Candidates>? = null,
    /** Null while loading. */
    val similar: List<SimilarReview>? = null,
    val similarStatus: SimilarStatus = SimilarStatus(),
    /** "On this phone": storage left and what free-up would offer; null while it is read. */
    val deviceSpace: DeviceSpace? = null,
    /** Files selected in a section's grid. */
    val selection: Set<Long> = emptySet(),
    val confirm: CleanUpDelete? = null,
    val deleted: CleanUpDeleted? = null,
) {
    val loaded: Boolean get() = duplicates != null && candidates != null && similar != null

    fun items(section: CleanUpSection): List<MediaItem> = when (section) {
        CleanUpSection.DUPLICATES -> duplicates.orEmpty().flatMap { it.deletable }
        CleanUpSection.SIMILAR_SHOTS -> similar.orEmpty().flatMap { it.deletable }
        else -> categories(section).flatMap { it.items }
    }

    /** The non-empty categories of a section, in their order. */
    fun categories(section: CleanUpSection): List<Cleanup.Candidates> =
        candidates.orEmpty().filter { it.category in section.categories }

    fun bytes(section: CleanUpSection): Long = items(section).sumOf { it.size }

    /** "Up to X can be freed": over all sections, each file counted once (a large video can also be a copy). */
    val totalBytes: Long get() = CleanupTotals.bytes(CleanUpSection.entries.map { items(it) })

    /** Up to [PREVIEWS] pictures for a section's row: the largest, or the kept copies and shots. */
    fun previews(section: CleanUpSection): List<MediaItem> = when (section) {
        CleanUpSection.DUPLICATES -> duplicates.orEmpty().mapNotNull { r -> r.copies.find { it.fileId == r.keptId } }

        CleanUpSection.SIMILAR_SHOTS -> similar.orEmpty().mapNotNull { r ->
            r.shots.find { r.isKept(it) }?.let(r::shown)
        }

        else -> items(section).sortedByDescending { it.size }
    }.take(PREVIEWS)

    fun selectedItems(section: CleanUpSection): List<MediaItem> = items(section).filter { it.fileId in selection }

    companion object {
        const val PREVIEWS = 6
    }
}

/**
 * Clean up (SPEC §7.15, as iOS §19.3): duplicates, large videos, screenshots and screen recordings from the library
 * index. Deletes go through the outbox to the server's trash bin, with Undo, like every delete (SPEC §2).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CleanUpViewModel @Inject constructor(
    accounts: AccountRepository,
    private val repository: CleanupRepository,
    private val outbox: Outbox,
    private val similarScheduler: SimilarScheduler,
    private val albums: AlbumRepository,
    private val comparison: SimilarComparison,
    private val deviceSpaces: DeviceSpaceSource,
) : ViewModel() {
    private val account = accounts.currentAccount
    private val chosen = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val chosenShots = MutableStateFlow<Map<Long, Long>>(emptyMap())
    private val local = MutableStateFlow(Local())

    private val duplicates = account.flatMapLatest { account ->
        if (account == null) flowOf(emptyList()) else repository.duplicates(account.id)
    }
    private val candidates = account.flatMapLatest { account ->
        if (account == null) flowOf(emptyList()) else repository.candidates(account.id)
    }

    private val similar = combine(
        account,
        comparison.enabled,
    ) { account, on -> account to on }.flatMapLatest { (account, on) ->
        if (account == null) {
            flowOf(emptyList<SimilarReview>() to SimilarStatus())
        } else if (!on) {
            // "Find similar photos" is off: nothing is compared, nothing was kept (as iOS).
            flowOf(emptyList<SimilarReview>() to SimilarStatus(off = true))
        } else {
            // Opening Clean up asks for a comparison in the background (charging, unmetered), as a sync does.
            similarScheduler.schedule(account.id)
            combine(
                repository.similarShots(account.id),
                repository.similarCounts(account.id),
                similarScheduler.running(account.id),
                chosenShots,
            ) { sets, counts, running, picks ->
                sets.map { set ->
                    val pick = picks[set.id]?.takeIf { id -> set.shots.any { it.first().fileId == id } }
                    val best = set.shots.firstOrNull { shot -> shot.any { it.fileId == set.group.best } }
                    SimilarReview(set, pick ?: best?.first()?.fileId ?: set.group.best, userChose = pick != null)
                } to SimilarStatus(counts, running)
            }
        }
    }

    private val deviceSpace = account.flatMapLatest { account ->
        if (account == null) flowOf(null) else deviceSpaces.space(account.id)
    }

    val state: StateFlow<CleanUpUiState> = combine(
        combine(duplicates, candidates, similar, ::Triple),
        chosen,
        local,
        deviceSpace,
    ) { (sets, found, similarResult), picks, local, space ->
        val (series, similarStatus) = similarResult
        val reviews = sets.map { set ->
            val pick = picks[set.id]?.takeIf { id -> set.group.items.any { it.fileId == id } }
            DuplicateReview(set, pick ?: set.suggested.fileId, userChose = pick != null)
        }
        val present = found.flatMap { c -> c.items.map { it.fileId } }.toSet()
        CleanUpUiState(
            duplicates = reviews,
            candidates = found,
            similar = series,
            similarStatus = similarStatus,
            deviceSpace = space,
            selection = local.selection.filterTo(mutableSetOf()) { it in present },
            confirm = local.confirm,
            deleted = local.deleted,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), CleanUpUiState())

    /** Keeps [fileId] of a set of copies instead of the suggested one. */
    fun keep(setId: String, fileId: Long) {
        chosen.update { it + (setId to fileId) }
    }

    /** Asks before deleting the copies of a set besides the kept one; names the albums they would leave. */
    fun askDeleteCopies(setId: String) {
        val review = state.value.duplicates?.find { it.set.id == setId } ?: return
        val items = review.deletable
        if (items.isEmpty()) return
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            val losing = repository.albumsLosing(current.id, items.map { it.fileId }, review.keptId)
            // Only the user's own files can be in their albums (AL-4).
            val kept = review.copies.find { it.fileId == review.keptId }
            val own = kept != null && kept.isInOwnFiles && kept.mountType.isNullOrEmpty()
            val keep = KeepInAlbums(review.keptId, losing.map { it.id }).takeIf { own && losing.isNotEmpty() }
            val confirm = CleanUpDelete(items, losing.map { it.name }, keep, keptShared = !own && losing.isNotEmpty())
            local.update { it.copy(confirm = confirm) }
        }
    }

    /** Keeps the shot [shotId] (its first file) of a series instead of the best shot. */
    fun keepShot(setId: Long, shotId: Long) {
        chosenShots.update { it + (setId to shotId) }
    }

    /** Asks before deleting the other shots of a series. */
    fun askDeleteShots(setId: Long) {
        val items = state.value.similar?.find { it.set.id == setId }?.deletable.orEmpty()
        if (items.isNotEmpty()) local.update { it.copy(confirm = CleanUpDelete(items)) }
    }

    /** Compares the photos now, at the user's request, instead of waiting for the charger. */
    fun compareNow() {
        viewModelScope.launch { account.first()?.let { similarScheduler.compareNow(it.id) } }
    }

    /** "Turn on" where finding similar photos is off. */
    fun turnOnSimilar() {
        viewModelScope.launch { comparison.setEnabled(true) }
    }

    fun toggle(fileId: Long) {
        local.update {
            it.copy(selection = if (fileId in it.selection) it.selection - fileId else it.selection + fileId)
        }
    }

    /** Selects all of a section, or nothing when all are selected. */
    fun toggleAll(section: CleanUpSection) {
        val ids = state.value.items(section).map { it.fileId }.toSet()
        local.update { it.copy(selection = if (it.selection.containsAll(ids)) emptySet() else ids) }
    }

    fun clearSelection() {
        local.update { it.copy(selection = emptySet()) }
    }

    fun askDeleteSelection(section: CleanUpSection) {
        val items = state.value.selectedItems(section)
        if (items.isNotEmpty()) local.update { it.copy(confirm = CleanUpDelete(items)) }
    }

    fun dismissConfirm() {
        local.update { it.copy(confirm = null) }
    }

    /**
     * Moves the confirmed files to the server's trash bin, through the outbox, with Undo. With [keepInAlbums] the kept
     * duplicate first goes into the albums the deleted copies leave (queued before the deletes, as iOS).
     */
    fun confirmDelete(keepInAlbums: Boolean = false) {
        val request = local.value.confirm ?: return
        local.update { it.copy(confirm = null, selection = emptySet()) }
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            request.keep?.takeIf { keepInAlbums }?.let { keep ->
                keep.albumIds.forEach { albums.add(current.id, it, listOf(keep.keptId)) }
            }
            val pending = outbox.delete(current.id, request.items.map { it.fileId })
            local.update { it.copy(deleted = CleanUpDeleted(request.items.size, pending)) }
        }
    }

    fun undoDelete() {
        val notice = local.value.deleted ?: return
        local.update { it.copy(deleted = null) }
        viewModelScope.launch { outbox.undo(notice.pending) }
    }

    fun deletedShown() {
        local.update { it.copy(deleted = null) }
    }

    private data class Local(
        val selection: Set<Long> = emptySet(),
        val confirm: CleanUpDelete? = null,
        val deleted: CleanUpDeleted? = null,
    )

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
