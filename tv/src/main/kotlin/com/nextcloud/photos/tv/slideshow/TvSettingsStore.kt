/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.slideshow

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.nextcloud.photos.core.model.AccountId
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** The TV's slideshow settings (SPEC §9, as iOS `TVSettings`): time per photo, family slideshow album, clock. */
data class TvSlideshowSettings(
    val intervalSeconds: Int = DEFAULT_INTERVAL,
    /** The album of the family slideshow and the screensaver; null: none chosen. */
    val familyAlbumId: Long? = null,
    /** The family slideshow shows the time and date in large type, like a picture frame. */
    val showsClock: Boolean = true,
    /** The account whose album [familyAlbumId] is; null for one chosen before the TV had several accounts. */
    val familyAccountId: String? = null,
) {
    /** The family album of [account]: album ids are per account, so another account's choice is none. */
    fun familyAlbumId(account: AccountId): Long? =
        familyAlbumId?.takeIf { familyAccountId == null || familyAccountId == account.value }

    companion object {
        /** The times per photo Settings offers, in seconds (as iOS `SlideshowPlan.intervals` on the TV). */
        val INTERVALS = listOf(2, 3, 5, 10, 20)
        const val DEFAULT_INTERVAL = 5

        /** The time after [seconds] in [INTERVALS], round and round. */
        fun nextInterval(seconds: Int): Int = INTERVALS[(INTERVALS.indexOf(seconds) + 1).mod(INTERVALS.size)]
    }
}

@Singleton
class TvSettingsStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())

    val settings: StateFlow<TvSlideshowSettings> = state.asStateFlow()

    fun setInterval(seconds: Int) = update { it.copy(intervalSeconds = seconds) }

    fun setFamilyAlbum(account: AccountId, id: Long?) = update {
        it.copy(familyAlbumId = id, familyAccountId = account.value.takeIf { id != null })
    }.also {
        // A new album starts a new order.
        prefs.edit {
            putLong(SEED, Random.nextLong())
            putLong(POSITION, 0)
        }
    }

    fun setShowsClock(shows: Boolean) = update { it.copy(showsClock = shows) }

    /** The family slideshow's shuffle seed: the same until another album is chosen. */
    val familySeed: ULong
        get() {
            if (!prefs.contains(SEED)) prefs.edit { putLong(SEED, Random.nextLong()) }
            return prefs.getLong(SEED, 0).toULong()
        }

    /** Where the family slideshow is, so it goes on there after a restart. */
    var familyPosition: Long
        get() = prefs.getLong(POSITION, 0)
        set(value) = prefs.edit { putLong(POSITION, value) }

    /** [account] was logged out while others stay: its family album goes, the other settings stay. */
    fun forget(account: AccountId) {
        val settings = state.value
        if (settings.familyAlbumId != null && settings.familyAccountId in setOf(null, account.value)) {
            setFamilyAlbum(account, null)
        }
    }

    /** Logging out of the last account forgets everything. */
    fun clear() {
        prefs.edit { clear() }
        state.value = TvSlideshowSettings()
    }

    private fun update(change: (TvSlideshowSettings) -> TvSlideshowSettings) {
        val next = change(state.value)
        prefs.edit {
            putInt(INTERVAL, next.intervalSeconds)
            if (next.familyAlbumId == null) remove(ALBUM) else putLong(ALBUM, next.familyAlbumId)
            if (next.familyAccountId == null) remove(ALBUM_ACCOUNT) else putString(ALBUM_ACCOUNT, next.familyAccountId)
            putBoolean(CLOCK, next.showsClock)
        }
        state.value = next
    }

    private fun read() = TvSlideshowSettings(
        intervalSeconds = prefs.getInt(INTERVAL, TvSlideshowSettings.DEFAULT_INTERVAL),
        familyAlbumId = if (prefs.contains(ALBUM)) prefs.getLong(ALBUM, 0) else null,
        showsClock = prefs.getBoolean(CLOCK, true),
        familyAccountId = prefs.getString(ALBUM_ACCOUNT, null),
    )

    private companion object {
        const val FILE = "tv-slideshow"
        const val INTERVAL = "interval"
        const val ALBUM = "family-album"
        const val ALBUM_ACCOUNT = "family-album-account"
        const val CLOCK = "clock"
        const val SEED = "family-seed"
        const val POSITION = "family-position"
    }
}
