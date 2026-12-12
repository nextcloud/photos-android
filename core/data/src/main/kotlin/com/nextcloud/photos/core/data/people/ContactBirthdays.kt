/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.people

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.database.library.ContactBirthdayEntity
import com.nextcloud.photos.core.domain.memories.Birthdays
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.ContactBirthday
import com.nextcloud.photos.core.model.PersonBirthday
import com.nextcloud.photos.core.network.contacts.ContactsService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/** Plans the birthday reminders again (bound in core/notifications): the birthdays or the setting changed. */
fun interface BirthdayReminders {
    suspend fun reschedule()
}

private val Context.birthdayStore: DataStore<Preferences> by preferencesDataStore(name = "contact_birthdays")

/**
 * Birthdays from the user's Nextcloud Contacts (SPEC §7.9, as iOS §22.3 `ContactBirthdays`): read over CardDAV once a
 * day after a sync (read-only; nothing is written to the contacts), kept in the account's library database, matched
 * with the named people. The photos of matched people are read when they were not yet (they are otherwise read when a
 * person opens), so their birthday memories have them. A server without contacts or birthdays shows nothing.
 * "Birthdays from Contacts" (on by default, on this device) turned off deletes the birthdays read.
 */
@Singleton
class ContactBirthdays internal constructor(
    private val store: DataStore<Preferences>,
    private val databases: LibraryDatabases,
    private val accounts: AccountRepository,
    private val credentials: AccountCredentialsProvider,
    private val service: ContactsService,
    private val people: PeopleRepository,
    private val reminders: BirthdayReminders,
    private val clock: Clock,
    private val scope: CoroutineScope,
) {
    @Suppress("LongParameterList") // the store, the contacts and the people they are matched with
    @Inject
    constructor(
        @ApplicationContext context: Context,
        databases: LibraryDatabases,
        accounts: AccountRepository,
        credentials: AccountCredentialsProvider,
        service: ContactsService,
        people: PeopleRepository,
        // A provider: the reminders read the birthdays from here.
        reminders: Provider<BirthdayReminders>,
        clock: Clock,
    ) : this(
        context.birthdayStore,
        databases,
        accounts,
        credentials,
        service,
        people,
        { reminders.get().reschedule() },
        clock,
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
    )

    private val running = ConcurrentHashMap<AccountId, Mutex>()

    /** "Birthdays from Contacts" (default on). */
    val enabled: Flow<Boolean> = store.data.map { it[ENABLED] ?: true }.distinctUntilChanged()

    /** The named people of [account] with their birthday; nothing while the setting is off. */
    fun personBirthdays(account: AccountId): Flow<List<PersonBirthday>> {
        val db = databases.get(account)
        return combine(enabled, db.contactBirthdayDao().observeAll(), db.personDao().observeAll()) {
                on,
                contacts,
                persons,
            ->
            if (on) Birthdays.match(persons.map { it.person.name }, contacts.map { it.toModel() }) else emptyList()
        }.distinctUntilChanged()
    }

    /** Turns the feature on (reads the birthdays now) or off (deletes them and the reminders). */
    suspend fun setEnabled(enabled: Boolean) {
        store.edit { it[ENABLED] = enabled }
        if (!enabled) {
            accounts.accounts.first().forEach { account ->
                databases.get(account.id).contactBirthdayDao().deleteAll()
                store.edit { it.remove(readAtKey(account.id)) }
            }
        } else {
            accounts.currentAccount.first()?.let { refreshIfDue(it) }
        }
        reminders.reschedule()
    }

    /** Runs [refreshIfDue] in the background: a sync does not wait for it. */
    fun start(account: Account) {
        scope.launch { refreshIfDue(account) }
    }

    /**
     * Reads the birthdays when the last read is a day ago, then the photos of matched people not read for a day, and
     * plans the reminders. Failures (no address books, offline) end the run quietly: the next sync tries again.
     */
    suspend fun refreshIfDue(account: Account) {
        if (!enabled.first()) return
        val lock = running.getOrPut(account.id) { Mutex() }
        if (!lock.tryLock()) return
        try {
            val db = databases.get(account.id)
            val now = clock.millis()
            val readAt = store.data.first()[readAtKey(account.id)]
            if (readAt == null || now - readAt >= REFRESH_INTERVAL_MS) {
                val birthdays = service.birthdays(credentials.credentials(account))
                db.contactBirthdayDao().replace(birthdays.map { it.toEntity() })
                store.edit { it[readAtKey(account.id)] = now }
                PhotosLog.d(TAG, "${birthdays.size} birthdays read")
            }
            readPhotos(account, now)
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            // No contacts (no address books, or the server refuses): nothing to show, as without birthdays.
            PhotosLog.d(TAG, "Birthdays not read", e)
        } finally {
            lock.unlock()
        }
        reminders.reschedule()
    }

    /** The photos of the people with a birthday, where they were not read for a day. */
    private suspend fun readPhotos(account: Account, now: Long) {
        val dao = databases.get(account.id).personDao()
        val matched = personBirthdays(account.id).first().map { it.person }.toSet()
        dao.all()
            .filter { it.name in matched && now - (it.contentFetchedAt ?: 0) >= REFRESH_INTERVAL_MS }
            .forEach { person -> people.refreshContent(account, person.id) }
    }

    internal companion object {
        const val TAG = "Birthdays"

        /** The contacts are read again after this long (as iOS). */
        const val REFRESH_INTERVAL_MS = 24 * 60 * 60 * 1000L

        val ENABLED = booleanPreferencesKey("enabled")

        fun readAtKey(account: AccountId) = longPreferencesKey("read_at_${account.value}")

        private const val NICKNAME_SEPARATOR = "\n"

        fun ContactBirthdayEntity.toModel() = ContactBirthday(
            uid = uid,
            name = name,
            givenName = givenName,
            nicknames = nicknames.split(NICKNAME_SEPARATOR).filter { it.isNotEmpty() },
            month = month,
            day = day,
            year = year,
        )

        fun ContactBirthday.toEntity() = ContactBirthdayEntity(
            uid = uid,
            name = name,
            givenName = givenName,
            nicknames = nicknames.joinToString(NICKNAME_SEPARATOR),
            month = month,
            day = day,
            year = year,
        )
    }
}
