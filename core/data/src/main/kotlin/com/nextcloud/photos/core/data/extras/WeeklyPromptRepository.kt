/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.extras

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.domain.extras.WeeklyPrompt
import com.nextcloud.photos.core.domain.extras.WeeklyPrompts
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.TimelineFilter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** The weekly prompts' options (as iOS `WeeklyPromptSettings`): off by default, and so is the reminder. */
data class WeeklyPromptConfig(
    val enabled: Boolean = false,
    val reminders: Boolean = false,
    /** When prompts were first turned on (epoch day); the history goes back to that week. */
    val enabledSince: Long? = null,
    /** The invitation card in Memories was dismissed. */
    val invitationDismissed: Boolean = false,
)

/** A week's prompt with what the user did for it (as iOS `PromptWeek`). */
data class PromptWeek(
    val prompt: WeeklyPrompt,
    /** The prompt's album, when it exists. */
    val album: Album?,
    /** Photos in that album taken in the prompt's week, newest first. */
    val photos: List<TimelineEntry>,
)

/** Plans the weekend reminder again (bound in core/notifications): the setting changed or photos were added. */
fun interface WeeklyPromptReminders {
    suspend fun reschedule()
}

private val Context.promptStore: DataStore<Preferences> by preferencesDataStore(name = "weekly_prompts")

/**
 * Weekly photo prompts (SPEC §8, as iOS §16.7.3): a built-in theme each week; photos taken that week go into an
 * ordinary album ("Prompt: Reflections") when the user adds them. The options are on this device (as iOS).
 */
@Singleton
class WeeklyPromptRepository internal constructor(
    private val store: DataStore<Preferences>,
    private val albums: AlbumRepository,
    private val library: LibraryRepository,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        albums: AlbumRepository,
        library: LibraryRepository,
    ) : this(context.promptStore, albums, library)

    val config: Flow<WeeklyPromptConfig> = store.data.map {
        WeeklyPromptConfig(
            enabled = it[ENABLED] ?: false,
            reminders = it[REMINDERS] ?: false,
            enabledSince = it[ENABLED_SINCE],
            invitationDismissed = it[INVITATION_DISMISSED] ?: false,
        )
    }

    /** Turns prompts on or off; the first time on is remembered for the history. */
    suspend fun setEnabled(enabled: Boolean, today: LocalDate) {
        store.edit {
            it[ENABLED] = enabled
            if (enabled && it[ENABLED_SINCE] == null) it[ENABLED_SINCE] = today.toEpochDay()
        }
    }

    suspend fun setReminders(enabled: Boolean) {
        store.edit { it[REMINDERS] = enabled }
    }

    suspend fun dismissInvitation() {
        store.edit { it[INVITATION_DISMISSED] = true }
    }

    /** The prompt's album: an own album of its name. */
    fun album(account: AccountId, albumName: String): Flow<Album?> =
        albums.albums(account).map { list -> list.firstOrNull { !it.sharedWithMe && it.name == albumName } }

    /** The prompt with its album and the album's photos of its week. */
    fun week(account: AccountId, prompt: WeeklyPrompt, albumName: String, zone: ZoneId = ZoneId.systemDefault()) =
        album(account, albumName).flatMapLatest { album ->
            if (album == null) {
                flowOf(PromptWeek(prompt, null, emptyList()))
            } else {
                library.albumTimeline(account, album.id, zone = zone).map { entries ->
                    PromptWeek(prompt, album, entries.filter { prompt.contains(CaptureTime.localDate(it, zone)) })
                }
            }
        }

    /** The user's own photos and videos taken in the prompt's week, newest first. */
    suspend fun photosTaken(account: AccountId, prompt: WeeklyPrompt, zone: ZoneId = ZoneId.systemDefault()) =
        library.timeline(account, TimelineFilter.ALL, zone = zone).first()
            .filter { it.isInOwnFiles && !it.isOnDevice && prompt.contains(CaptureTime.localDate(it, zone)) }

    /** Adds [fileIds] to the prompt's album, making the album when it is not there yet. */
    suspend fun add(account: AccountId, albumName: String, fileIds: List<Long>) {
        if (fileIds.isEmpty()) return
        val albumId = album(account, albumName).first()?.id ?: albums.create(account, albumName)
        albums.add(account, albumId, fileIds)
    }

    /** Whether photos were added to this week's prompt (no reminder then). */
    suspend fun currentWeekDone(account: AccountId, prompt: WeeklyPrompt, albumName: String): Boolean =
        week(account, prompt, albumName).first().photos.isNotEmpty()

    private companion object {
        val ENABLED = booleanPreferencesKey("enabled")
        val REMINDERS = booleanPreferencesKey("reminders")
        val ENABLED_SINCE = longPreferencesKey("enabled_since")
        val INVITATION_DISMISSED = booleanPreferencesKey("invitation_dismissed")
    }
}

/** The first day of the week in the user's region (as iOS's calendar). */
fun firstDayOfWeek(locale: Locale = Locale.getDefault()): DayOfWeek = WeekFields.of(locale).firstDayOfWeek
