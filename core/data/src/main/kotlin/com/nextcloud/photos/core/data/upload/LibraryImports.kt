/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import androidx.exifinterface.media.ExifInterface
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.domain.libraryimport.ExportFile
import com.nextcloud.photos.core.domain.libraryimport.ExportFiles
import com.nextcloud.photos.core.domain.libraryimport.ImportItem
import com.nextcloud.photos.core.domain.libraryimport.ImportMatcher
import com.nextcloud.photos.core.domain.libraryimport.ImportMetadata
import com.nextcloud.photos.core.domain.libraryimport.ImportOptions
import com.nextcloud.photos.core.domain.libraryimport.ImportPlan
import com.nextcloud.photos.core.domain.libraryimport.ImportSkipReason
import com.nextcloud.photos.core.domain.libraryimport.TimeSource
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.ServerMediaFile
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.FileOperations
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.backup.BackupLookupService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What a library import has done so far (SPEC §7.18.9, as iOS `ImportProgress` and `ImportSummary`). Files are handed
 * to the upload queue, which sends them; [queued] counts those.
 */
data class LibraryImportProgress(
    val plan: ImportPlan,
    val phase: Phase = Phase.RUNNING,
    val processed: Int = 0,
    val queued: Int = 0,
    /** Already on the server (the backup's rules and the import's own), not uploaded again. */
    val duplicates: Int = 0,
    val failed: Int = 0,
    val favorites: Int = 0,
    val captions: Int = 0,
    /** Photos that got the export's capture time, position or caption written into them. */
    val metadataAdded: Int = 0,
    val archived: Int = 0,
    val albums: Int = 0,
    val currentName: String? = null,
    /** Why the import stopped ([Phase.STOPPED]). */
    val stopReason: StopReason? = null,
    /** Files that could not be imported: "name: why" (at most [MAX_FAILURES], as iOS). */
    val failures: List<String> = emptyList(),
    /** The server folder the import goes to. */
    val destination: String = "",
    /** The report file of a finished import (as iOS `writeReport`), kept in the account's folder; null before. */
    val report: File? = null,
) {
    enum class Phase { RUNNING, FINISHED, CANCELLED, STOPPED }

    enum class StopReason { OFFLINE, LOGIN, NO_SPACE, OTHER }

    val total: Int get() = plan.items.size
    val isRunning: Boolean get() = phase == Phase.RUNNING

    /** Things that should have arrived and did not (iOS `ImportSummary.notImported`). */
    val notImported: Int get() = failed + (total - processed) + LOSS_REASONS.sumOf { plan.skipped[it] ?: 0 }

    /** Every photo of the exports is on its way, apart from what was left out on purpose (deleted, conversations). */
    val nothingLost: Boolean get() = notImported == 0

    /** Notes that [name] could not be imported because of [why]. */
    fun failing(name: String, why: String, count: Int = 1): LibraryImportProgress = copy(
        failed = failed + count,
        failures = if (failures.size < MAX_FAILURES) failures + "$name: $why" else failures,
    )

    companion object {
        /** At most this many failures are listed in the report (as iOS). */
        const val MAX_FAILURES = 200

        val LOSS_REASONS = setOf(
            ImportSkipReason.MISSING_FILE,
            ImportSkipReason.LISTED_WITHOUT_FILE,
            ImportSkipReason.UNREADABLE_INDEX,
            ImportSkipReason.UNSUPPORTED_TYPE,
        )
    }
}

/**
 * Writes the plain-text report of a finished import (as iOS `LibraryImporter.writeReport`): kept in the account's
 * folder and uploaded next to the photos. Bound where the texts are (feature/upload).
 */
fun interface ImportReports {
    /** The report file of [progress] for [account], or null when it could not be written. */
    suspend fun write(account: Account, progress: LibraryImportProgress, options: ImportOptions): File?
}

/**
 * Imports the photos and videos of the chosen exports into the user's Nextcloud (SPEC §7.18.9, as iOS §15.7
 * `LibraryImporter`). For each day of photos one server search finds what is there already ([ImportMatcher]); those
 * get the export's favourite and albums. The rest goes into the upload queue: files of unpacked exports and of ZIP
 * parts are read where they are (nothing is unpacked), a photo whose own metadata lacks the export's capture time,
 * position or caption gets a copy with them written in (EXIF; JPEG, PNG and WebP). The capture time (or the posting
 * time when nothing better is known) is the file's time; hidden photos go to the archive; after the upload the queue
 * sets favourites, captions as comments, positions it could not write and albums ([ImportActions]). A journal per plan
 * makes it resumable: what was queued or found is not handled again.
 */
@Singleton
@Suppress("LongParameterList", "TooManyFunctions")
class LibraryImports @Inject constructor(
    private val queue: UploadQueue,
    private val lookup: BackupLookupService,
    private val credentials: AccountCredentialsProvider,
    private val storage: AccountStorage,
    private val sources: UploadSources,
    private val albums: ImportAlbums,
    private val files: FileOperations,
    private val reports: ImportReports,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutable = MutableStateFlow<LibraryImportProgress?>(null)
    private var job: Job? = null

    /** The import running or finished last; null before one and after [dismiss]. */
    val progress: StateFlow<LibraryImportProgress?> = mutable.asStateFlow()

    /** Starts importing [plan] of [export] (which the import closes when it ends) into [account]. */
    fun start(account: Account, export: ExportFiles, plan: ImportPlan, options: ImportOptions) {
        job?.cancel()
        mutable.value = LibraryImportProgress(plan, destination = options.destination)
        job = scope.launch {
            try {
                run(account, export, plan, options)
            } finally {
                export.close()
            }
        }
    }

    /** Stops the import; what was queued goes on uploading, the rest is handled when the same exports are imported. */
    fun stop() {
        job?.cancel()
        mutable.update { if (it?.isRunning == true) it.copy(phase = LibraryImportProgress.Phase.CANCELLED) else it }
    }

    fun dismiss() {
        if (mutable.value?.isRunning != true) mutable.value = null
    }

    internal suspend fun run(
        account: Account,
        export: ExportFiles,
        plan: ImportPlan,
        options: ImportOptions,
        zone: ZoneId = ZoneId.systemDefault(),
    ) {
        mutable.value = LibraryImportProgress(plan, destination = options.destination)
        try {
            val run = Run(account, credentials.credentials(account), export, plan, options, zone)
            run.importAll()
            run.finish()
            update { it.copy(phase = LibraryImportProgress.Phase.FINISHED, currentName = null) }
            mutable.value?.let { done -> reports.write(account, done, options) }?.let { file ->
                update { it.copy(report = file) }
            }
        } catch (e: CancellationException) {
            update { it.copy(phase = LibraryImportProgress.Phase.CANCELLED, currentName = null) }
            throw e
        } catch (e: NetworkException) {
            PhotosLog.w(TAG, "Import stopped", e)
            val login = e.failure == NetworkFailure.UNAUTHORIZED
            stopped(if (login) LibraryImportProgress.StopReason.LOGIN else LibraryImportProgress.StopReason.OFFLINE)
        } catch (e: NoSpaceException) {
            PhotosLog.w(TAG, "Import stopped: no space", e)
            stopped(LibraryImportProgress.StopReason.NO_SPACE)
        } catch (e: IOException) {
            PhotosLog.w(TAG, "Import stopped", e)
            stopped(LibraryImportProgress.StopReason.OTHER)
        }
    }

    private fun stopped(reason: LibraryImportProgress.StopReason) = update {
        it.copy(phase = LibraryImportProgress.Phase.STOPPED, stopReason = reason, currentName = null)
    }

    private fun update(change: (LibraryImportProgress) -> LibraryImportProgress) = mutable.update { it?.let(change) }

    private class NoSpaceException : IOException("Not enough free space")

    /** One run of an import. */
    private inner class Run(
        val account: Account,
        val client: ClientCredentials,
        val export: ExportFiles,
        val plan: ImportPlan,
        val options: ImportOptions,
        val zone: ZoneId,
    ) {
        val journalFile = File(storage.filesDir(account.id), "import-${plan.key}.json")
        var journal = loadJournal()
        val albumIds = mutableMapOf<String, Long>()

        suspend fun importAll() {
            val done = plan.items.filter { it.id in journal.entries }
            update { it.copy(processed = done.size, queued = done.count { journal.entries[it.id] == QUEUED }) }
            for (window in ImportMatcher.windows(plan.items.filter { it.id !in journal.entries })) {
                currentCoroutineContext().ensureActive()
                val candidates = candidates(window)
                val batch = mutableListOf<Pair<ImportItem, ImportFile>>()
                for (item in window) handle(item, candidates, window)?.let { batch += item to it }
                enqueue(batch)
                saveJournal()
            }
        }

        /** A duplicate is handled at once; the queue's file of a new item is returned. */
        suspend fun handle(item: ImportItem, candidates: List<ServerMediaFile>, window: List<ImportItem>): ImportFile? {
            currentCoroutineContext().ensureActive()
            update { it.copy(currentName = item.name) }
            val match = ImportMatcher.match(item, candidates, window)
            if (match != null) {
                duplicate(item, match.first)
                return null
            }
            return prepare(item)
        }

        fun finish() {
            journal = journal.copy(finished = true)
            saveJournal()
        }

        suspend fun candidates(window: List<ImportItem>): List<ServerMediaFile> {
            val span = ImportMatcher.searchSpan(window) ?: return emptyList()
            // Also 14 h around, for EXIF times read without their offset (as iOS).
            return lookup.byTime(client, span.first - SHIFT, span.last + SHIFT)
        }

        /** On the server already: the copy there gets the export's favourite and albums. */
        suspend fun duplicate(item: ImportItem, file: ServerMediaFile) {
            if (options.favorites && item.metadata.favorite) {
                try {
                    files.setFavorite(client, file.path, true)
                } catch (e: NetworkException) {
                    if (stopsImport(e)) throw e
                    PhotosLog.w(TAG, "Import: the favourite of a file on the server failed", e)
                }
            }
            val media = UploadedMedia(
                file.fileId,
                file.path,
                file.mimeType ?: "",
                file.size,
                file.originalDateTime ?: 0,
                file.etag,
            )
            albumIdsOf(item).forEach { albums.addUploaded(account.id, it, media) }
            journal = journal.with(item.id, DUPLICATE)
            update { it.copy(processed = it.processed + 1, duplicates = it.duplicates + 1) }
        }

        /** The queue's file for [item]: read in place, or a copy with the export's details written into it. */
        suspend fun prepare(item: ImportItem): ImportFile? {
            var current = item
            val present = if (item.kind == MediaKind.IMAGE) present(item.file) else null
            val embedded = present?.captureTime
            if (embedded != null) {
                if (!item.metadata.isCaptureTime) {
                    // No capture time in the export (or only a posting time): the file's own is better, and lets the
                    // server's copy be found.
                    current =
                        item.copy(metadata = item.metadata.copy(takenAt = embedded, timeSource = TimeSource.CAPTURE))
                    val candidates = lookup.byTime(client, embedded - MARGIN - SHIFT, embedded + MARGIN + SHIFT)
                    ImportMatcher.match(current, candidates)?.let {
                        duplicate(current, it.first)
                        return null
                    }
                } else if (item.metadata.timeSource == TimeSource.CAPTURE_MINUTE &&
                    kotlin.math.abs(embedded - (item.takenAt ?: 0)) < MINUTE
                ) {
                    // Apple's list has minutes only; the file has the seconds.
                    current =
                        item.copy(metadata = item.metadata.copy(takenAt = embedded, timeSource = TimeSource.CAPTURE))
                }
            }
            return try {
                file(current, present)
            } catch (e: NoSpaceException) {
                throw e
            } catch (e: IOException) {
                PhotosLog.w(TAG, "Import: a file cannot be read", e)
                journal = journal.with(item.id, FAILED)
                update { it.failing(item.name, e.message ?: e.javaClass.simpleName).copy(processed = it.processed + 1) }
                null
            }
        }

        private suspend fun file(item: ImportItem, present: Present?): ImportFile {
            val metadata = item.metadata
            val missing = Missing.of(metadata, present)
            val rewrite = options.addMissingMetadata && item.kind == MediaKind.IMAGE &&
                ImportMetadataWriter.canWrite(item.name) && missing.any
            val document = item.file.archive?.let { export.archives[it].document }
            // Files of ZIPs unpacked from a part are copied: the unpacked ZIP goes when the import ends.
            val staged = rewrite || (item.file.archive != null && document == null)
            val uri = when {
                staged -> stage(item, metadata.takeIf { rewrite }, missing)
                document != null -> ZipEntryUris.encode(document, item.file.entry ?: throw IOException("No entry"))
                else -> item.file.location ?: throw IOException("No location")
            }
            if (rewrite) update { it.copy(metadataAdded = it.metadataAdded + 1) }
            return ImportFile(
                uri = uri,
                folder = options.folder(item, zone),
                capturedAt = item.takenAt,
                name = item.name,
                staged = staged,
                actions = actions(item, present, rewrite && missing.location).takeUnless { it.isEmpty },
            )
        }

        /** What the queue does after the upload; a position the file lacks and did not get is set on the server. */
        private suspend fun actions(item: ImportItem, present: Present?, locationWritten: Boolean): ImportActions {
            val metadata = item.metadata
            val serverLocation = metadata.hasLocation && present?.hasLocation != true && !locationWritten
            return ImportActions(
                favorite = options.favorites && metadata.favorite,
                caption = metadata.caption.takeIf { options.captionsAsComments },
                latitude = metadata.latitude.takeIf { serverLocation },
                longitude = metadata.longitude.takeIf { serverLocation },
                albumIds = albumIdsOf(item),
            )
        }

        /** A copy of [item] in the staging folder, with what is missing written into it when [metadata] is given. */
        private fun stage(item: ImportItem, metadata: ImportMetadata?, missing: Missing): String {
            val target = sources.newStagingFile()
            val free = target.parentFile?.usableSpace ?: Long.MAX_VALUE
            if (free < item.size + SPACE_MARGIN) {
                target.delete()
                throw NoSpaceException()
            }
            try {
                export.open(item.file).use { input -> target.outputStream().use { input.copyTo(it) } }
                if (metadata != null) {
                    ImportMetadataWriter.write(target, item.name, metadata, missing, zone)
                }
            } catch (e: IOException) {
                target.delete()
                throw e
            }
            return android.net.Uri.fromFile(target).toString()
        }

        /** What the photo's own metadata has (read from the start of the file; null when it cannot be read). */
        private fun present(file: ExportFile): Present? = try {
            export.open(file).use { ImportMetadataWriter.present(it, zone) }
        } catch (e: IOException) {
            PhotosLog.w(TAG, "Import: no metadata", e)
            null
        }

        suspend fun albumIdsOf(item: ImportItem): List<Long> {
            if (!options.createAlbums) return emptyList()
            return item.albums.map { title ->
                val name = ImportOptions.albumName(title)
                albumIds[name] ?: albums.ownAlbumNamed(account.id, name).also {
                    albumIds[name] = it
                    update { progress -> progress.copy(albums = albumIds.size) }
                }
            }.distinct()
        }

        suspend fun enqueue(batch: List<Pair<ImportItem, ImportFile>>) {
            if (batch.isEmpty()) return
            val count = queue.enqueueImport(account.id, batch.map { it.second })
            batch.forEach { (item, _) -> journal = journal.with(item.id, QUEUED) }
            // The queue leaves out files it cannot read; which ones is not known here.
            val unreadable = batch.size - count
            val favorites = batch.count { it.second.actions?.favorite == true }
            val captions = batch.count { it.second.actions?.caption != null }
            val archived = batch.count { it.first.metadata.hidden && options.hiddenToArchive }
            update {
                it.copy(
                    processed = it.processed + batch.size,
                    queued = it.queued + count,
                    failed = it.failed + unreadable,
                    failures = if (unreadable > 0 && it.failures.size < LibraryImportProgress.MAX_FAILURES) {
                        it.failures + "$UNREADABLE: $unreadable"
                    } else {
                        it.failures
                    },
                    favorites = it.favorites + favorites,
                    captions = it.captions + captions,
                    archived = it.archived + archived,
                )
            }
        }

        private fun loadJournal(): Journal {
            val loaded = runCatching { json.decodeFromString(Journal.serializer(), journalFile.readText()) }.getOrNull()
            // A finished import of the same files runs again from the start: what is on the server now is looked up
            // again (the user may have deleted photos since).
            return loaded?.takeUnless { it.finished } ?: Journal()
        }

        fun saveJournal() {
            try {
                journalFile.parentFile?.mkdirs()
                val temporary = File(journalFile.parentFile, journalFile.name + ".tmp")
                temporary.writeText(json.encodeToString(Journal.serializer(), journal))
                temporary.renameTo(journalFile)
            } catch (e: IOException) {
                PhotosLog.w(TAG, "Keeping the import journal failed", e)
            }
        }
    }

    /** The record of an import, so that a stopped one continues where it stopped (as iOS `ImportJournal`). */
    @Serializable
    internal data class Journal(val entries: Map<String, String> = emptyMap(), val finished: Boolean = false) {
        fun with(id: String, state: String) = copy(entries = entries + (id to state))
    }

    companion object {
        private const val TAG = "LibraryImports"
        private const val QUEUED = "queued"
        private const val DUPLICATE = "duplicate"
        private const val FAILED = "failed"

        /** The failures' line for files the upload queue could not read (their names are not known here). */
        private const val UNREADABLE = "Files the upload queue could not read"
        private const val SHIFT = 14 * 3600L
        private const val MARGIN = 2L
        private const val MINUTE = 60L

        /** Free space the next copy needs beyond its own size (as iOS). */
        private const val SPACE_MARGIN = 200L shl 20
        private val json = Json { ignoreUnknownKeys = true }

        /** Errors after which no other file can be imported either. */
        fun stopsImport(e: NetworkException): Boolean = e.failure in setOf(
            NetworkFailure.UNAUTHORIZED,
            NetworkFailure.UNREACHABLE,
            NetworkFailure.UNTRUSTED_CERTIFICATE,
            NetworkFailure.MAINTENANCE,
        )
    }
}

/** What a photo lacks of what the export knows (nothing when its metadata cannot be read). */
internal data class Missing(val time: Boolean, val location: Boolean, val caption: Boolean) {
    val any: Boolean get() = time || location || caption

    companion object {
        fun of(metadata: ImportMetadata, present: Present?): Missing {
            if (present == null) return Missing(time = false, location = false, caption = false)
            return Missing(
                time = !present.hasCaptureTime && metadata.isCaptureTime,
                location = !present.hasLocation && metadata.hasLocation,
                caption = !present.hasDescription &&
                    metadata.caption?.let(ImportMetadataWriter::canWriteCaption) == true,
            )
        }
    }
}

/** What a photo's own metadata has. */
internal data class Present(
    val captureTime: Long?,
    val hasCaptureTime: Boolean,
    val hasLocation: Boolean,
    val hasDescription: Boolean,
)

/**
 * Puts what an export knows about a photo into the photo's own metadata when the file lacks it (as iOS
 * `ImportMetadataWriter`): the capture time (EXIF `DateTimeOriginal` with its offset, in this device's time zone),
 * the position (GPS) and an ASCII caption (`ImageDescription`). Only metadata is rewritten, the picture is not encoded
 * again. androidx ExifInterface writes JPEG, PNG and WebP (iOS also HEIC and TIFF); other files are uploaded as they
 * are, the capture time still arrives as the file's time.
 */
internal object ImportMetadataWriter {
    private val writable = setOf("jpg", "jpeg", "png", "webp")

    fun canWrite(name: String): Boolean = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in writable

    /**
     * EXIF's `ImageDescription` is ASCII, and ExifInterface writes neither IPTC nor XMP: other captions are kept as
     * comments only.
     */
    fun canWriteCaption(caption: String): Boolean = caption.all { it.code < ASCII_END }

    fun present(input: java.io.InputStream, zone: ZoneId): Present {
        val exif = ExifInterface(input)
        val original = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
        val offset = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
        return Present(
            captureTime = original?.let { exifTime(it, offset, zone) },
            hasCaptureTime = original != null,
            hasLocation = exif.latLong != null,
            hasDescription = !exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)?.trim().isNullOrEmpty(),
        )
    }

    /** `2023:10:07 16:52:20` with `+02:00`; without an offset in [zone] (as the server reads it). */
    fun exifTime(text: String, offset: String?, zone: ZoneId): Long? {
        val local = runCatching {
            java.time.LocalDateTime.parse(text.take(EXIF_LENGTH), EXIF_FORMAT)
        }.getOrNull() ?: return null
        val parsed = offset?.let { runCatching { java.time.ZoneOffset.of(it.trim()) }.getOrNull() }
        return parsed?.let { local.toEpochSecond(it) } ?: local.atZone(zone).toEpochSecond()
    }

    fun write(file: File, name: String, metadata: ImportMetadata, missing: Missing, zone: ZoneId) {
        if (!canWrite(name)) return
        val exif = ExifInterface(file)
        val taken = metadata.takenAt
        if (missing.time && taken != null) {
            val time = Instant.ofEpochSecond(taken).atZone(zone)
            val text = EXIF_FORMAT.format(time)
            val offset = com.nextcloud.photos.core.data.organize.MetadataRewriter.exifOffset(time.offset.totalSeconds)
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, text)
            exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, text)
            exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, offset)
            exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, offset)
        }
        val latitude = metadata.latitude
        val longitude = metadata.longitude
        if (missing.location && latitude != null && longitude != null) {
            exif.setLatLong(latitude, longitude)
            metadata.altitude?.let { exif.setAltitude(it) }
        }
        if (missing.caption) exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, metadata.caption)
        exif.saveAttributes()
    }

    private const val EXIF_LENGTH = 19
    private const val ASCII_END = 0x80
    private val EXIF_FORMAT = java.time.format.DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.ROOT)
}
