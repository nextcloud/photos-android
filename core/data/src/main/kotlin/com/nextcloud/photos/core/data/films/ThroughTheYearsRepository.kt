/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.films

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.people.ContactBirthdays
import com.nextcloud.photos.core.data.people.PeopleRepository
import com.nextcloud.photos.core.domain.films.FilmCrop
import com.nextcloud.photos.core.domain.films.ThroughTheYears
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.network.NetworkException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

private val Context.throughTheYearsStore: DataStore<Preferences> by preferencesDataStore(name = "through_the_years")

/**
 * What "Through the years" remembers on this device (as iOS): the speed, and the birthdays the user gave in the film,
 * per account and person (Recognize has no birthdays; one from the user's Contacts is used when none was given).
 */
@Singleton
class ThroughTheYearsSettings internal constructor(private val store: DataStore<Preferences>) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context.throughTheYearsStore)

    val speed: Flow<ThroughTheYears.Speed> = store.data.map { preferences ->
        ThroughTheYears.Speed.entries.firstOrNull { it.name == preferences[SPEED] } ?: ThroughTheYears.Speed.NORMAL
    }.distinctUntilChanged()

    suspend fun setSpeed(speed: ThroughTheYears.Speed) {
        store.edit { it[SPEED] = speed.name }
    }

    fun birthday(account: AccountId, person: String): Flow<LocalDate?> = store.data.map { preferences ->
        preferences[birthdayKey(account, person)]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    }.distinctUntilChanged()

    /** Keeps [date] as [person]'s birthday; null forgets it. */
    suspend fun setBirthday(account: AccountId, person: String, date: LocalDate?) {
        store.edit { preferences ->
            val key = birthdayKey(account, person)
            if (date == null) preferences.remove(key) else preferences[key] = date.toString()
        }
    }

    internal companion object {
        val SPEED = stringPreferencesKey("speed")

        fun birthdayKey(account: AccountId, person: String) = stringPreferencesKey("birthday_${account.value}_$person")
    }
}

/** A photo of the film's person: its [sample] for the choice and the [item] it is. */
data class YearsPhoto(val sample: ThroughTheYears.Sample, val item: MediaItem)

/**
 * The photos and birthday of a person's "Through the years" film (SPEC §8, as iOS §16.6 FS-1): Recognize's photos of
 * the person with the box of their face, still images only, not archived ones.
 */
class ThroughTheYearsRepository @Inject constructor(
    private val databases: LibraryDatabases,
    private val people: PeopleRepository,
    private val library: LibraryRepository,
    private val contacts: ContactBirthdays,
    private val settings: ThroughTheYearsSettings,
) {
    /** The people offered in Memories: named, not hidden, with at least six photos, most photographed first. */
    fun candidates(account: AccountId): Flow<List<Person>> = people.people(account).map { all ->
        all.filter { !it.unnamed && !it.hidden && it.count >= MINIMUM_PHOTOS }
            .sortedByDescending { it.count }
            .take(ROW_LIMIT)
    }

    suspend fun person(account: AccountId, name: String): Person? = people.named(account, name)

    /**
     * The person's photos, read from the server again first (as iOS); offline the ones read last time are used.
     * Oldest first.
     */
    suspend fun photos(account: Account, personId: Long, zone: ZoneId = ZoneId.systemDefault()): List<YearsPhoto> {
        try {
            people.refreshContent(account, personId)
        } catch (e: NetworkException) {
            PhotosLog.w(TAG, "Through the years: the person's photos could not be read again", e)
        }
        val entries = library.personTimeline(account.id, personId, zone).first()
            .filter { it.kind == MediaKind.IMAGE }
        val boxes = databases.get(account.id).personDao().itemsOf(personId).groupBy { it.fileId }
        val items = entries.map { it.fileId }.chunked(CHUNK)
            .flatMap { library.items(account.id, it) }
            .associateBy { it.fileId }
        return entries.mapNotNull { entry ->
            val item = items[entry.fileId] ?: return@mapNotNull null
            val face = boxes[entry.fileId]?.firstNotNullOfOrNull { face ->
                val x = face.faceX ?: return@firstNotNullOfOrNull null
                val y = face.faceY ?: return@firstNotNullOfOrNull null
                val width = face.faceWidth ?: return@firstNotNullOfOrNull null
                val height = face.faceHeight ?: return@firstNotNullOfOrNull null
                FilmCrop(x, y, width, height)
            }
            val width = entry.width ?: 0
            val height = entry.height ?: 0
            val ratio = if (width > 0 && height > 0) width.toDouble() / height else DEFAULT_RATIO
            val sample = ThroughTheYears.Sample(
                fileId = entry.fileId,
                date = CaptureTime.localDate(entry, zone),
                face = face,
                isFavorite = entry.favorite,
                aspectRatio = ratio,
            )
            YearsPhoto(sample, item)
        }.sortedBy { it.sample.date }
    }

    /**
     * The person's birthday for the age under the faces: the one the user gave in the film, else the one in their
     * Nextcloud Contacts (with a year); null when neither is known.
     */
    fun birthday(account: AccountId, person: String): Flow<ThroughTheYearsBirthday?> = combine(
        settings.birthday(account, person),
        contacts.personBirthdays(account),
    ) { given, fromContacts ->
        given?.let { ThroughTheYearsBirthday(it, fromContacts = false) }
            ?: fromContacts.firstOrNull { it.person == person }?.contact?.let { contact ->
                contact.year?.let { year ->
                    runCatching { LocalDate.of(year, contact.month, contact.day) }.getOrNull()
                }
            }?.let { ThroughTheYearsBirthday(it, fromContacts = true) }
    }.distinctUntilChanged()

    private companion object {
        const val TAG = "ThroughTheYears"
        const val MINIMUM_PHOTOS = 6
        const val ROW_LIMIT = 12
        const val CHUNK = 900
        const val DEFAULT_RATIO = 4.0 / 3
    }
}

/** A birthday for the ages, and whether it came from the user's Contacts (it cannot be removed in the film then). */
data class ThroughTheYearsBirthday(val date: LocalDate, val fromContacts: Boolean)
