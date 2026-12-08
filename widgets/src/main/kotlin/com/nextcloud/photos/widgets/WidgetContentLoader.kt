/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets

import android.content.Context
import com.nextcloud.photos.core.backup.BackupStatusSource
import com.nextcloud.photos.core.backup.BackupStatusText
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.domain.links.DeepLink
import com.nextcloud.photos.core.domain.links.DeepLinks
import com.nextcloud.photos.core.domain.widgets.PhotoRotation
import com.nextcloud.photos.core.domain.widgets.WidgetPhotos
import com.nextcloud.photos.core.domain.widgets.WidgetRefresh
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.model.WidgetConfig
import com.nextcloud.photos.core.model.WidgetSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject

/**
 * What a widget shows now (SPEC §7.22): read only from the account's library database and the preview cache. With
 * app lock on, nothing of the library is read at all; archived photos and videos are never shown.
 */
class WidgetContentLoader @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val settings: SettingsRepository,
    private val library: WidgetLibrary,
    private val backup: BackupStatusSource,
    private val previews: WidgetPreviews,
    private val clock: Clock,
) {
    /** A photo widget of [kind] with [config], its photo decoded to at most [maxEdge] pixels. */
    suspend fun photo(kind: WidgetKind, config: WidgetConfig, maxEdge: Int): WidgetContent {
        val title = title(kind, config)
        if (settings.settings.first().appLock) return WidgetContent.Message(WidgetContent.Reason.LOCKED, title)
        val account = account(config) ?: return WidgetContent.Message(WidgetContent.Reason.SIGNED_OUT, title)
        val chosen = when (kind) {
            WidgetKind.ON_THIS_DAY -> onThisDay(account)
            else -> fromSource(kind, account, config)
        } ?: return WidgetContent.Message(WidgetContent.Reason.EMPTY, title)
        val image = previews.load(account, chosen.fileId, chosen.etag, maxEdge)
        return WidgetContent.Photo(image, chosen.title, chosen.subtitle, chosen.link)
    }

    /** The backup's status for the account shown in the app (SPEC §7.18.5). */
    suspend fun backup(): WidgetContent {
        val account = accounts.currentAccount.first()
            ?: return WidgetContent.Message(WidgetContent.Reason.SIGNED_OUT, context.getString(R.string.widget_backup))
        val status = backup.status(account.id).first()
        return WidgetContent.Backup(BackupStatusText.of(context.resources, status), status.phase.active)
    }

    /** The widget's account, else the one shown in the app. */
    private suspend fun account(config: WidgetConfig): Account? =
        config.account?.let { accounts.get(AccountId(it)) } ?: accounts.currentAccount.first()

    /** A photo that was chosen, with what is written on it and where a tap goes. */
    private data class Chosen(
        val fileId: Long,
        val etag: String,
        val title: String,
        val subtitle: String?,
        val link: String,
    )

    private suspend fun fromSource(kind: WidgetKind, account: Account, config: WidgetConfig): Chosen? {
        val source = config.source
        val candidates = library.photos(account, source)
        val interval = if (kind.timing) config.interval.millis else WidgetRefresh.DEFAULT.millis
        val seed = if (kind.timing && !config.shuffle) null else PhotoRotation.seed(source.key)
        val photo = WidgetPhotos.pick(candidates, clock.millis(), interval, seed) {
            previews.has(account, it.fileId, it.etag)
        } ?: return null
        val day = day(photo)
        // The frame names the place, else the day; the album widget its album (SPEC §7.22, as iOS).
        val (title, subtitle) = if (kind == WidgetKind.ALBUM) {
            title(kind, config) to day
        } else {
            val place = library.place(account, photo.fileId)
            (place ?: day) to day.takeIf { place != null }
        }
        // Photos of an album open the album, where all of them are (a shared album's are not in the library).
        val link = when (source) {
            is WidgetSource.Album -> DeepLink.Album(source.name, source.shared)

            // A person's photos open the person (PE-3), where all of them are.
            is WidgetSource.Person -> DeepLink.Person(source.name)

            else -> DeepLink.Photo(photo.fileId)
        }
        return Chosen(photo.fileId, photo.etag, title, subtitle, DeepLinks.url(link, account))
    }

    /** On this day (ME-1): its photos, nearest year first, one per hour; "3 years ago" on it, its memory on a tap. */
    private suspend fun onThisDay(account: Account): Chosen? {
        val (photo, memory) = WidgetPhotos.pick(
            library.onThisDay(account),
            clock.millis(),
            WidgetRefresh.DEFAULT.millis,
            seed = null,
        ) { (photo, _) -> previews.has(account, photo.fileId, photo.etag) } ?: return null
        val count = (memory.kind as? MemoryKind.YearsAgo)?.years ?: 0
        return Chosen(
            photo.fileId,
            photo.etag,
            context.resources.getQuantityString(R.plurals.widget_years_ago, count, count),
            day(photo),
            DeepLinks.url(DeepLink.Memory(memory.id), account),
        )
    }

    /** The widget's own name for its photos ("Favourites", an album's name, "On this day"). */
    private fun title(kind: WidgetKind, config: WidgetConfig): String = when {
        kind == WidgetKind.ON_THIS_DAY -> context.getString(R.string.widget_on_this_day)

        else -> when (val source = config.source) {
            WidgetSource.Favorites -> context.getString(R.string.widget_source_favorites)
            WidgetSource.Memories -> context.getString(R.string.widget_source_memories)
            WidgetSource.Library -> context.getString(R.string.widget_source_library)
            is WidgetSource.Album -> source.name
            is WidgetSource.Person -> source.name
        }
    }

    /** The day the photo was taken, where it was taken when the camera wrote the offset (TL-2). */
    private fun day(photo: WidgetCandidate): String {
        val zone = photo.offset?.let { ZoneOffset.ofTotalSeconds(it) } ?: ZoneId.systemDefault()
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .format(Instant.ofEpochSecond(photo.captureTime).atZone(zone))
    }
}
