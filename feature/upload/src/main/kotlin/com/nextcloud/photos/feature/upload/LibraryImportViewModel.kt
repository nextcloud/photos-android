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
import com.nextcloud.photos.core.data.upload.ImportReports
import com.nextcloud.photos.core.data.upload.LibraryImportProgress
import com.nextcloud.photos.core.data.upload.LibraryImports
import com.nextcloud.photos.core.data.upload.UploadQueue
import com.nextcloud.photos.core.domain.libraryimport.ExportFiles
import com.nextcloud.photos.core.domain.libraryimport.ImportOptions
import com.nextcloud.photos.core.domain.libraryimport.ImportPlan
import com.nextcloud.photos.core.domain.libraryimport.ImportPlanner
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.PhotosConfig
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

/**
 * The import of other services' exports (SPEC §7.18.9, as iOS's Import Library sheet): how to get the exports, the
 * files being read, what they hold with the options, then the import's progress and its "Welcome home" summary.
 */
sealed interface LibraryImportState {
    /** How to get each export, and the pickers. [failed]: the files picked last could not be read. */
    data class Start(val failed: Boolean = false) : LibraryImportState

    data class Reading(val found: Int = 0) : LibraryImportState

    /** What the exports hold, where it goes and how. */
    data class Ready(val plan: ImportPlan, val options: ImportOptions) : LibraryImportState {
        val canImport: Boolean get() = plan.items.isNotEmpty() && options.destination.isNotBlank()
    }

    /** Running, stopped or finished ([LibraryImportProgress.phase]). */
    data class Importing(val progress: LibraryImportProgress) : LibraryImportState
}

@HiltViewModel
class LibraryImportViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val imports: LibraryImports,
    private val queue: UploadQueue,
    private val source: ExportSource,
) : ViewModel() {
    private val open = MutableStateFlow(false)
    private val local = MutableStateFlow<LibraryImportState>(LibraryImportState.Start())
    private var reading: Job? = null

    /** The files read and not yet handed to the import, closed when they are not imported. */
    private var files: ExportFiles? = null

    /** The sheet's state; null while it is closed. A running or finished import shows its progress. */
    val state: StateFlow<LibraryImportState?> = combine(open, local, imports.progress) { isOpen, current, progress ->
        when {
            !isOpen -> null

            progress != null && current !is LibraryImportState.Reading && current !is LibraryImportState.Ready ->
                LibraryImportState.Importing(progress)

            else -> current
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun show() {
        open.value = true
    }

    /** Reads what the user picked: [documents] (ZIP parts, files) and [trees] (folders). */
    fun read(documents: List<String>, trees: List<String>) {
        if (documents.isEmpty() && trees.isEmpty()) return
        reading?.cancel()
        release()
        imports.dismiss()
        local.value = LibraryImportState.Reading()
        reading = viewModelScope.launch {
            try {
                val export = source.open(documents, trees) { count ->
                    local.update { if (it is LibraryImportState.Reading) it.copy(found = count) else it }
                }
                files = export
                val plan = withContext(Dispatchers.Default) { ImportPlanner.plan(export) }
                val account = accounts.currentAccount.first()
                val folder = account?.let { queue.destination(it) } ?: PhotosConfig.DEFAULT_FOLDER
                local.value = LibraryImportState.Ready(plan, ImportOptions(destination = folder))
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                PhotosLog.w(TAG, "Reading the exports failed", e)
                release()
                local.value = LibraryImportState.Start(failed = true)
            } catch (e: SecurityException) {
                PhotosLog.w(TAG, "No access to the exports", e)
                release()
                local.value = LibraryImportState.Start(failed = true)
            }
        }
    }

    fun setOptions(options: ImportOptions) = local.update {
        if (it is LibraryImportState.Ready) it.copy(options = options) else it
    }

    /** Starts the import; it goes on with the sheet closed while the app runs. */
    fun import() {
        val ready = local.value as? LibraryImportState.Ready ?: return
        val export = files ?: return
        if (!ready.canImport) return
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            files = null
            imports.start(account, export, ready.plan, ready.options)
            local.value = LibraryImportState.Start()
        }
    }

    fun stop() = imports.stop()

    /** Back to the start: a finished import is forgotten, exports read and not imported are closed. */
    fun restart() {
        reading?.cancel()
        release()
        imports.dismiss()
        local.value = LibraryImportState.Start()
    }

    fun close() {
        reading?.cancel()
        release()
        if (local.value !is LibraryImportState.Importing) local.value = LibraryImportState.Start()
        if (imports.progress.value?.isRunning != true) imports.dismiss()
        open.value = false
    }

    private fun release() {
        files?.close()
        files = null
    }

    override fun onCleared() = release()

    private companion object {
        const val TAG = "LibraryImport"
    }
}

/** The exports of the app: picked documents and document trees. */
@Module
@InstallIn(SingletonComponent::class)
abstract class LibraryImportModule {
    @Binds
    abstract fun exportSource(impl: DocumentExportSource): ExportSource

    @Binds
    abstract fun importReports(impl: ImportReportWriter): ImportReports
}
