/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import android.content.Context
import android.content.res.Resources
import android.net.Uri
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.upload.ImportFile
import com.nextcloud.photos.core.data.upload.ImportReports
import com.nextcloud.photos.core.data.upload.LibraryImportProgress
import com.nextcloud.photos.core.data.upload.UploadQueue
import com.nextcloud.photos.core.data.upload.UploadSources
import com.nextcloud.photos.core.domain.libraryimport.ImportOptions
import com.nextcloud.photos.core.domain.libraryimport.ImportSkipReason
import com.nextcloud.photos.core.domain.libraryimport.ImportSourceKind
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import javax.inject.Inject

/**
 * The plain-text report of a library import (SPEC §7.18.9, as iOS `ImportSummary.reportText`): what was imported,
 * from where, what was left out and why, and what did not arrive.
 */
object ImportReport {
    fun text(
        resources: Resources,
        progress: LibraryImportProgress,
        destination: String,
        date: ZonedDateTime,
        locale: Locale,
        zone: ZoneId = date.zone,
    ): String {
        val lines = mutableListOf<String>()
        lines += resources.getString(R.string.library_import_report_title)
        lines +=
            date.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.SHORT).withLocale(locale))
        lines += ""
        lines += headline(resources, progress, zone)
        lines += if (progress.nothingLost) {
            resources.getString(R.string.library_import_report_nothing_lost)
        } else {
            resources.getQuantityString(
                R.plurals.library_import_report_not_imported,
                progress.notImported,
                progress.notImported,
            )
        }
        lines += ""
        lines += counts(resources, progress)
        lines += resources.getString(R.string.library_import_report_destination, destination)
        lines += sourcesAndLeftOut(resources, progress)
        lines += notImported(resources, progress)
        return lines.joinToString("\n") + "\n"
    }

    /** What arrived and what the import did to it. */
    private fun counts(resources: Resources, progress: LibraryImportProgress): List<String> = buildList {
        val plan = progress.plan
        add(line(resources, R.string.library_import_report_uploaded, progress.queued))
        add(line(resources, R.string.library_import_report_already_there, progress.duplicates))
        val copies = plan.duplicatesInExport + plan.duplicatesAcrossSources
        if (copies > 0) add(line(resources, R.string.library_import_report_copies, copies))
        if (progress.favorites > 0) add(line(resources, R.string.library_import_report_favorites, progress.favorites))
        if (progress.captions > 0) add(line(resources, R.string.library_import_report_captions, progress.captions))
        if (progress.metadataAdded > 0) {
            add(line(resources, R.string.library_import_report_metadata, progress.metadataAdded))
        }
        if (progress.archived > 0) add(line(resources, R.string.library_import_report_archived, progress.archived))
    }

    /** The sources with their counts, then what was left out and why, with examples. */
    private fun sourcesAndLeftOut(resources: Resources, progress: LibraryImportProgress): List<String> = buildList {
        val plan = progress.plan
        if (plan.sources.isNotEmpty()) {
            add("")
            add(resources.getString(R.string.library_import_report_sources))
            plan.sources.forEach { (source, count) -> add("- ${resources.getString(sourceName(source))}: $count") }
        }
        val reasons = ImportSkipReason.entries.filter { it in plan.skipped }
        if (reasons.isNotEmpty()) {
            add("")
            add(resources.getString(R.string.library_import_left_out))
            reasons.forEach { reason ->
                add("- ${resources.getString(reasonText(reason))}: ${plan.skipped[reason] ?: 0}")
                plan.skippedExamples[reason].orEmpty().forEach { add("    $it") }
            }
        }
    }

    /** What did not arrive: not reached yet (stopped), and each file that failed with why. */
    private fun notImported(resources: Resources, progress: LibraryImportProgress): List<String> = buildList {
        val notReached = progress.total - progress.processed
        if (progress.failed == 0 && notReached == 0) return@buildList
        add("")
        add(resources.getString(R.string.library_import_report_failed_heading))
        if (notReached > 0) add("- " + line(resources, R.string.library_import_report_not_reached, notReached))
        progress.failures.forEach { add("- $it") }
    }

    /** "48213 photos and videos · 312 albums · from 2004 to 2026" (as iOS `ImportSummary.headline`). */
    fun headline(resources: Resources, progress: LibraryImportProgress, zone: ZoneId): String {
        val home = progress.queued + progress.duplicates
        val parts = mutableListOf(resources.getQuantityString(R.plurals.library_import_home_count, home, home))
        if (progress.albums > 0) {
            parts +=
                resources.getQuantityString(R.plurals.library_import_report_albums, progress.albums, progress.albums)
        }
        progress.plan.years(zone)?.let { years ->
            parts += if (years.first == years.last) {
                resources.getString(R.string.library_import_report_year, years.first.toString())
            } else {
                resources.getString(R.string.library_import_report_years, years.first.toString(), years.last.toString())
            }
        }
        return parts.joinToString(" · ")
    }

    private fun line(resources: Resources, label: Int, count: Int) = resources.getString(label, count)

    fun sourceName(source: ImportSourceKind): Int = when (source) {
        ImportSourceKind.GOOGLE_PHOTOS -> R.string.library_import_source_google
        ImportSourceKind.ICLOUD_PHOTOS -> R.string.library_import_source_icloud
        ImportSourceKind.FACEBOOK -> R.string.library_import_source_facebook
        ImportSourceKind.INSTAGRAM -> R.string.library_import_source_instagram
        ImportSourceKind.FILES -> R.string.library_import_source_files
    }

    fun reasonText(reason: ImportSkipReason): Int = when (reason) {
        ImportSkipReason.DELETED -> R.string.library_import_skip_deleted
        ImportSkipReason.MESSAGES -> R.string.library_import_skip_messages
        ImportSkipReason.MISSING_FILE -> R.string.library_import_skip_missing
        ImportSkipReason.UNSUPPORTED_TYPE -> R.string.library_import_skip_unsupported
        ImportSkipReason.UNREADABLE_INDEX -> R.string.library_import_skip_unreadable
        ImportSkipReason.LISTED_WITHOUT_FILE -> R.string.library_import_skip_listed
    }
}

/**
 * Writes the report into `files/accounts/<id>/Reports/` and puts a copy into the upload queue for the import's
 * destination folder, next to the photos (best effort, as iOS: the local copy is what the summary shares).
 */
class ImportReportWriter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val storage: AccountStorage,
    private val queue: UploadQueue,
    private val sources: UploadSources,
    private val clock: Clock,
) : ImportReports {
    override suspend fun write(account: Account, progress: LibraryImportProgress, options: ImportOptions): File? =
        withContext(Dispatchers.IO) {
            val now = ZonedDateTime.now(clock.withZone(ZoneId.systemDefault()))
            val locale = context.resources.configuration.locales[0]
            val text = ImportReport.text(context.resources, progress, options.destination, now, locale)
            val name = context.getString(R.string.library_import_report_file, now.format(FILE_DATE))
            val file = File(File(storage.filesDir(account.id), REPORTS), name)
            try {
                file.parentFile?.mkdirs()
                file.writeText(text)
            } catch (e: IOException) {
                PhotosLog.w(TAG, "Writing the import report failed", e)
                return@withContext null
            }
            try {
                // The queue removes its copy once uploaded; the report here stays.
                val copy = sources.newStagingFile()
                file.copyTo(copy, overwrite = true)
                queue.enqueueImport(
                    account.id,
                    listOf(ImportFile(Uri.fromFile(copy).toString(), options.destination, null, name, staged = true)),
                )
            } catch (e: IOException) {
                PhotosLog.w(TAG, "Uploading the import report failed", e)
            }
            file
        }

    private companion object {
        const val TAG = "ImportReport"
        const val REPORTS = "Reports"

        /** "2026-11-24 18.30", as iOS's file name. */
        val FILE_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm", Locale.ROOT)
    }
}
