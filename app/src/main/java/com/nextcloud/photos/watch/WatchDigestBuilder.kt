/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.watch

import android.content.Context
import com.nextcloud.photos.R
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.domain.companion.WatchCandidate
import com.nextcloud.photos.core.domain.companion.WatchDigestPlan
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.model.WatchDigest
import com.nextcloud.photos.core.ui.memories.MemoryText
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject

/** A digest and the JPEGs of its photos, by file name. */
class WatchPackage(val digest: WatchDigest, val files: Map<String, ByteArray>)

/**
 * Makes what the phone sends to the watch (SPEC §10, as iOS `CompanionExport.watchDigest`): On this day (else the
 * newest memory), favourites and the photo of the day. With app lock on, or without an account, an empty digest that
 * says so: the watch then shows nothing of the library.
 */
class WatchDigestBuilder @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val settings: SettingsRepository,
    private val library: WatchLibrary,
    private val images: WatchImages,
    private val clock: Clock,
) {
    suspend fun build(): WatchPackage {
        // The app's clock is in UTC; the day is the phone's.
        val day = clock.instant().atZone(ZoneId.systemDefault()).toLocalDate()
        if (settings.settings.first().appLock) {
            return WatchPackage(
                WatchDigest(day.toEpochDay(), locked = true),
                mapOf(),
            )
        }
        val account = accounts.currentAccount.first()
            ?: return WatchPackage(WatchDigest(day.toEpochDay(), signedOut = true), mapOf())

        val onThisDay = library.onThisDay(account)
        val fallback = if (onThisDay.isEmpty()) library.newestMemory(account) else null
        val selection = WatchDigestPlan.select(
            onThisDay = library.photos(account, onThisDay.flatMap { it.items }),
            fallbackMemory = fallback?.let { library.photos(account, it.items) }.orEmpty(),
            favorites = library.favorites(account),
            day = day,
        )

        val files = LinkedHashMap<String, ByteArray>()
        suspend fun sent(photos: List<WatchCandidate>) = photos.filter { photo ->
            val name = WatchDigest.fileName(photo.fileId, photo.etag)
            files.containsKey(name) || images.jpeg(account, photo)?.also { files[name] = it } != null
        }
        val today = sent(selection.onThisDay)
        val favorites = sent(selection.favorites)
        // Chosen again among the photos that could be sent, so the tile always has its photo.
        val photoOfTheDay = WatchDigestPlan.photoOfTheDay(
            today,
            favorites,
            day.toEpochDay(),
            { it.fileId },
            { it.favorite },
        )
        val title = when {
            today.isEmpty() -> null
            fallback != null -> MemoryText.title(context.resources, fallback, locale())
            else -> onThisDayTitle(onThisDay.mapNotNull { (it.kind as? MemoryKind.YearsAgo)?.years })
        }
        val digest = WatchDigest(
            day = day.toEpochDay(),
            onThisDayTitle = title,
            photos = today.map { it.photo(WatchDigest.Section.ON_THIS_DAY) } +
                favorites.map { it.photo(WatchDigest.Section.FAVORITES) },
            photoOfTheDay = photoOfTheDay?.fileId,
        )
        return WatchPackage(digest, files)
    }

    /** "3 years ago" when all of today's photos are of one year (as iOS), else "On this day". */
    private fun onThisDayTitle(years: List<Int>): String = years.distinct().singleOrNull()
        ?.let { context.resources.getQuantityString(R.plurals.watch_years_ago, it, it) }
        ?: context.getString(R.string.watch_on_this_day)

    private fun locale() = context.resources.configuration.locales[0]

    private fun WatchCandidate.photo(section: WatchDigest.Section) = WatchDigest.Photo(
        id = fileId,
        section = section,
        captureTime = captureTime,
        offset = offset,
        place = place,
        favorite = favorite,
        file = WatchDigest.fileName(fileId, etag),
    )
}
