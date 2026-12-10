/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.upload.CardImports
import com.nextcloud.photos.core.domain.cardimport.CardGroup
import com.nextcloud.photos.core.domain.cardimport.DestinationPattern
import com.nextcloud.photos.core.logging.PhotosLog
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.ZoneId
import javax.inject.Inject

/**
 * The import sheet of a camera, card or drive (SPEC §7.18.9, as iOS §15.2): its shots newest first (RAW + JPEG as one),
 * those already on the server left out while [newOnly], the folder pattern and what is chosen.
 *
 * @param onServer ids of the files that are on the server already
 * @param deselected the shots the user left out (by group id); all others are imported
 */
data class CardImportState(
    val name: String = "",
    val scanning: Boolean = true,
    val found: Int = 0,
    val checking: Boolean = false,
    val groups: List<CardGroup> = emptyList(),
    val onServer: Set<String> = emptySet(),
    val newOnly: Boolean = true,
    val deselected: Set<String> = emptySet(),
    val pattern: DestinationPattern = DestinationPattern.DEFAULT,
    val camera: String? = null,
    val failed: Boolean = false,
    /** The files were queued: how many (the sheet closes). */
    val queued: Int? = null,
) {
    /** The shots shown: with "New items only" those with a file not on the server yet. */
    val shown: List<CardGroup>
        get() = if (newOnly) groups.filter { group -> group.items.any { it.id !in onServer } } else groups

    /** What Import queues: the chosen shots, with "New items only" only their files not on the server. */
    val chosen: List<CardGroup>
        get() = shown.filter { it.id !in deselected }.mapNotNull { group ->
            if (!newOnly) {
                group
            } else {
                group.items.filter {
                    it.id !in onServer
                }.takeIf { it.isNotEmpty() }?.let(::CardGroup)
            }
        }

    val chosenFiles: Int get() = chosen.sumOf { it.items.size }

    /** The folder of the newest chosen shot, for the preview line. */
    fun sampleFolder(zone: ZoneId = ZoneId.systemDefault()): String =
        pattern.folder((chosen.firstOrNull() ?: groups.firstOrNull())?.capturedAt, camera, zone)

    val canImport: Boolean get() = !scanning && !checking && chosenFiles > 0 && pattern.isValid && queued == null
}

@HiltViewModel
class CardImportViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val imports: CardImports,
    private val source: CardSource,
) : ViewModel() {
    private val mutable = MutableStateFlow<CardImportState?>(null)

    /** The sheet's state; null while no card is open. */
    val state: StateFlow<CardImportState?> = mutable.asStateFlow()
    private var scan: Job? = null

    /** Opens the card the user picked ([tree]: a document tree). */
    fun open(tree: String) {
        scan?.cancel()
        mutable.value = CardImportState()
        scan = viewModelScope.launch {
            try {
                val card = source.read(tree) { count -> mutable.update { it?.copy(found = count) } }
                val groups = CardGroup.groups(card.items)
                mutable.update {
                    it?.copy(name = card.name, scanning = false, checking = true, groups = groups, camera = card.camera)
                }
                val account = accounts.currentAccount.first()
                val onServer = account?.let { imports.onServer(it, card.items) }.orEmpty()
                mutable.update { it?.copy(checking = false, onServer = onServer) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                PhotosLog.w(TAG, "Reading the card failed", e)
                mutable.update { it?.copy(scanning = false, checking = false, failed = true) }
            } catch (e: SecurityException) {
                PhotosLog.w(TAG, "No access to the card", e)
                mutable.update { it?.copy(scanning = false, checking = false, failed = true) }
            }
        }
    }

    fun setNewOnly(newOnly: Boolean) = mutable.update { it?.copy(newOnly = newOnly) }

    fun setPattern(pattern: String) = mutable.update { it?.copy(pattern = DestinationPattern(pattern)) }

    /** Chooses or leaves out a shot. */
    fun toggle(group: String) = mutable.update { state ->
        state?.copy(deselected = if (group in state.deselected) state.deselected - group else state.deselected + group)
    }

    /** Chooses all shots shown, or none when all are chosen. */
    fun toggleAll() = mutable.update { state ->
        state?.copy(deselected = if (state.deselected.isEmpty()) state.shown.map { it.id }.toSet() else emptySet())
    }

    /** Queues the chosen files for upload, each into its folder. */
    fun import() {
        val current = mutable.value?.takeIf { it.canImport } ?: return
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val count = imports.import(account.id, current.chosen, current.pattern, current.camera)
            mutable.update { it?.copy(queued = count) }
        }
    }

    fun close() {
        scan?.cancel()
        mutable.value = null
    }

    private companion object {
        const val TAG = "CardImport"
    }
}

/** The card reader of the app: the system's document trees. */
@Module
@InstallIn(SingletonComponent::class)
abstract class CardImportModule {
    @Binds
    abstract fun cardSource(impl: DocumentTreeCardSource): CardSource
}
