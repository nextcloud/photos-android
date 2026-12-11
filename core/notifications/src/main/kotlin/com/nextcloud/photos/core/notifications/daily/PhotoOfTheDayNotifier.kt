/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications.daily

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.text.format.DateFormat
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.domain.extras.DailyPhotoCandidate
import com.nextcloud.photos.core.domain.extras.DailyPhotoChoice
import com.nextcloud.photos.core.domain.extras.PhotoOfTheDay
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.notifications.AppNotifications
import com.nextcloud.photos.core.notifications.R
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

/** The photo of a notification: the server's 1024 px preview (bound in the app, through its image loader). */
fun interface NotificationImages {
    suspend fun bitmap(account: Account, fileId: Long, etag: String): Bitmap?
}

/** What a notification says (as iOS `PhotoOfTheDayNotifications.text`). */
data class PhotoOfTheDayText(val title: String, val body: String)

object PhotoOfTheDayTexts {
    fun text(resources: Resources, choice: DailyPhotoChoice?, locked: Boolean, locale: Locale): PhotoOfTheDayText {
        val title = resources.getString(R.string.photo_of_the_day_title)
        if (choice == null || locked) {
            return PhotoOfTheDayText(title, resources.getString(R.string.photo_of_the_day_locked))
        }
        val detail = when (val reason = choice.reason) {
            is DailyPhotoChoice.Reason.YearsAgo ->
                resources.getQuantityString(R.plurals.photo_of_the_day_years_ago, reason.years, reason.years)

            is DailyPhotoChoice.Reason.AroundThisDay ->
                resources.getQuantityString(R.plurals.photo_of_the_day_this_week, reason.years, reason.years)

            DailyPhotoChoice.Reason.Favorite -> {
                val pattern = DateFormat.getBestDateTimePattern(locale, "MMMMyyyy")
                val month = choice.takenOn.format(DateTimeFormatter.ofPattern(pattern, locale))
                resources.getString(R.string.photo_of_the_day_favorite, month)
            }
        }
        val place = choice.place?.takeIf { it.isNotEmpty() }
            ?: return PhotoOfTheDayText(title, detail)
        return PhotoOfTheDayText(title, resources.getString(R.string.photo_of_the_day_with_place, detail, place))
    }
}

/** The photos the choice is made of, from the account's library database only (as iOS `dailyPhotoCandidates`). */
class PhotoOfTheDayLibrary @Inject constructor(private val library: LibraryRepository) {
    class Pools(val onThisDay: List<DailyPhotoCandidate>, val favorites: List<DailyPhotoCandidate>)

    /**
     * Still images of the timeline (no videos, Live Photo videos or archived photos; the timeline folders apply)
     * within a few days of [day] in earlier years, and the favourites.
     */
    suspend fun pools(account: AccountId, day: LocalDate, zone: ZoneId): Pools {
        val photos = library.timeline(account, TimelineFilter.PHOTOS, zone = zone).first()
            .map { it to CaptureTime.localDate(it, zone) }
        val around = photos.filter { (_, date) -> PhotoOfTheDay.isAroundThisDay(date, day) }.take(LIMIT)
        val favorites = photos.filter { (entry, _) -> entry.favorite }.take(LIMIT)
        val ids = (around + favorites).map { it.first.fileId }.distinct()
        // In chunks: SQLite takes a limited number of arguments.
        val items = ids.chunked(CHUNK).flatMap { library.items(account, it) }.associateBy { it.fileId }
        val people = library.withPeople(account, ids)
        fun candidates(list: List<Pair<TimelineEntry, LocalDate>>) = list.map { (entry, date) ->
            val item = items[entry.fileId]
            DailyPhotoCandidate(
                fileId = entry.fileId,
                date = date,
                isFavorite = entry.favorite,
                width = entry.width ?: 0,
                height = entry.height ?: 0,
                name = item?.name.orEmpty(),
                mimeType = entry.mimeType,
                place = item?.place,
                hasPeople = entry.fileId in people,
            )
        }
        return Pools(candidates(around), candidates(favorites))
    }

    suspend fun etag(account: AccountId, fileId: Long): String? =
        library.items(account, listOf(fileId)).firstOrNull()?.etag

    private companion object {
        /** As iOS: at most this many of each pool. */
        const val LIMIT = 2000
        const val CHUNK = 900
    }
}

/**
 * Posts the photo of the day (SPEC §8, as iOS §15.8.4) for the account shown: the choice is made when the
 * notification goes out, so a photo archived in the meantime is never shown. With app lock on, the notification has
 * no photo, date or place. Tapping it opens the photo in the viewer (after the unlock).
 */
class PhotoOfTheDayNotifier @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val settings: SettingsRepository,
    private val daily: PhotoOfTheDaySettings,
    private val library: PhotoOfTheDayLibrary,
    private val images: NotificationImages,
    private val notifications: AppNotifications,
    private val clock: Clock,
) {
    /** Shows today's photo; false when there was nothing to show. */
    suspend fun post(): Boolean {
        if (!daily.config.first().enabled || !notifications.allowed()) return false
        val account = accounts.currentAccount.first() ?: return false
        val zone = ZoneId.systemDefault()
        val day = clock.instant().atZone(zone).toLocalDate()
        val pools = library.pools(account.id, day, zone)
        val shown = PhotoOfTheDay.recentlyShown(daily.history(), day)
        val choice = PhotoOfTheDay.choose(day, pools.onThisDay, pools.favorites, shown) ?: return false
        daily.record(day, choice.fileId)
        val locked = settings.settings.first().appLock
        val text = PhotoOfTheDayTexts.text(
            context.resources,
            choice,
            locked,
            context.resources.configuration.locales[0],
        )
        val bitmap = if (locked) {
            null
        } else {
            library.etag(account.id, choice.fileId)?.let { images.bitmap(account, choice.fileId, it) }
        }
        notifications.showPhotoOfTheDay(account, choice.fileId, text.title, text.body, bitmap)
        return true
    }
}
