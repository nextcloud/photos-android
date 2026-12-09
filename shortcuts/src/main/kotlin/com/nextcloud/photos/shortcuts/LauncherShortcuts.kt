/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.shortcuts

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.nextcloud.photos.core.data.shortcuts.AlbumShortcuts
import com.nextcloud.photos.core.domain.links.DeepLink
import com.nextcloud.photos.core.domain.links.DeepLinks
import com.nextcloud.photos.core.domain.shortcuts.RecentAlbum
import com.nextcloud.photos.core.domain.shortcuts.RecentAlbums
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Album
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** An album with its account, for its shortcut. */
data class AlbumShortcut(val account: Account, val album: Album)

/**
 * What the launcher's long press offers (SPEC §7.23): Search, On this day, Back up now while the backup engine runs
 * ([backup]), and the most recently opened albums ([recentAlbums], none while app lock is on, SPEC §12). Nothing
 * without an account.
 */
data class LauncherState(
    val signedIn: Boolean = false,
    val backup: Boolean = false,
    val recentAlbums: List<AlbumShortcut> = emptyList(),
)

/**
 * The launcher shortcuts (SPEC §7.23), all dynamic: a static `shortcuts.xml` would need the application id of each
 * build in it. An album's shortcut (recent or pinned) has the id `album/<account>/<local id>` and opens the album's
 * `nc-photos://` link of its account; a pinned one is renamed with the album, shows only "Album" while app lock is
 * on, and is disabled when its account is removed.
 */
@Singleton
class LauncherShortcuts @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val recents: RecentAlbumStore,
) : AlbumShortcuts {
    override val pinSupported: Boolean
        get() = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    override suspend fun opened(account: Account, album: Album) {
        recents.update { RecentAlbums.opened(it, RecentAlbum(account.id.value, album.id)) }
    }

    override fun pin(account: Account, album: Album): Boolean = pinSupported &&
        safely(false) { ShortcutManagerCompat.requestPinShortcut(context, albumShortcut(account, album), null) }

    /** Replaces the dynamic shortcuts with those of [state]. */
    fun publish(state: LauncherState) {
        val shortcuts = if (state.signedIn) {
            buildList {
                add(
                    fixed(
                        SEARCH,
                        R.string.shortcut_search_short,
                        R.string.shortcut_search_long,
                        R.drawable.ic_shortcut_search,
                        link(DeepLink.Search("")),
                    ),
                )
                add(
                    fixed(
                        ON_THIS_DAY,
                        R.string.shortcut_on_this_day_short,
                        R.string.shortcut_on_this_day_long,
                        R.drawable.ic_shortcut_on_this_day,
                        link(DeepLink.OnThisDay()),
                    ),
                )
                if (state.backup) {
                    add(
                        fixed(
                            BACK_UP_NOW,
                            R.string.shortcut_back_up_short,
                            R.string.shortcut_back_up_long,
                            R.drawable.ic_shortcut_backup,
                            ShortcutIntents.backUpNow(context),
                        ),
                    )
                }
                state.recentAlbums.forEach { add(albumBuilder(it.account, it.album)) }
            }
        } else {
            emptyList()
        }
        val max = safely(shortcuts.size) { ShortcutManagerCompat.getMaxShortcutCountPerActivity(context) }
        val ranked = shortcuts.take(max).mapIndexed { rank, shortcut -> shortcut.setRank(rank).build() }
        safely(Unit) { ShortcutManagerCompat.setDynamicShortcuts(context, ranked) }
    }

    /** The albums of the shortcuts pinned on the home screen, as account id and local id. */
    fun pinnedAlbums(): List<Pair<AccountId, Long>> =
        safely(emptyList()) { ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED) }
            .mapNotNull { albumOf(it.id) }

    /** Pinned album shortcuts follow their album's name; while app lock is on ([locked]) they say only "Album". */
    fun updatePinned(albums: List<AlbumShortcut>, locked: Boolean) {
        if (albums.isEmpty()) return
        safely(Unit) {
            ShortcutManagerCompat.updateShortcuts(context, albums.map { albumShortcut(it.account, it.album, locked) })
        }
    }

    /** An account was removed (SPEC §4.3): its album shortcuts go, and pinned ones are disabled. */
    fun forget(account: AccountId) {
        val ids = safely(emptyList()) {
            ShortcutManagerCompat.getShortcuts(
                context,
                ShortcutManagerCompat.FLAG_MATCH_PINNED or ShortcutManagerCompat.FLAG_MATCH_DYNAMIC,
            )
        }.map { it.id }.filter { albumOf(it)?.first == account }.distinct()
        if (ids.isEmpty()) return
        safely(Unit) {
            ShortcutManagerCompat.removeDynamicShortcuts(context, ids)
            ShortcutManagerCompat.disableShortcuts(context, ids, context.getString(R.string.shortcut_account_removed))
        }
    }

    private fun fixed(id: String, short: Int, long: Int, icon: Int, intent: Intent) =
        ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(context.getString(short))
            .setLongLabel(context.getString(long))
            .setIcon(IconCompat.createWithResource(context, icon))
            .setIntent(intent)

    private fun albumShortcut(account: Account, album: Album, locked: Boolean = false): ShortcutInfoCompat =
        albumBuilder(account, album, locked).build()

    private fun albumBuilder(account: Account, album: Album, locked: Boolean = false): ShortcutInfoCompat.Builder {
        val label = if (locked) context.getString(R.string.shortcut_album_locked) else album.name
        val url = DeepLinks.url(DeepLink.Album(album.name, album.sharedWithMe), account)
        return ShortcutInfoCompat.Builder(context, albumId(account.id, album.id))
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_album))
            .setIntent(ShortcutIntents.link(context, url))
    }

    private fun link(link: DeepLink) = ShortcutIntents.link(context, DeepLinks.url(link))

    /** The shortcut manager throws while the user is locked (direct boot) and limits calls from the background. */
    private inline fun <T> safely(fallback: T, block: () -> T): T = try {
        block()
    } catch (e: IllegalStateException) {
        PhotosLog.w(TAG, "Shortcuts not updated", e)
        fallback
    } catch (e: IllegalArgumentException) {
        PhotosLog.w(TAG, "Shortcuts not updated", e)
        fallback
    }

    companion object {
        const val SEARCH = "search"
        const val ON_THIS_DAY = "on_this_day"
        const val BACK_UP_NOW = "back_up_now"
        private const val ALBUM_PREFIX = "album/"
        private const val TAG = "Shortcuts"

        fun albumId(account: AccountId, album: Long) = "$ALBUM_PREFIX${account.value}/$album"

        /** The account and album of an album shortcut's id; null for the other shortcuts. */
        fun albumOf(id: String): Pair<AccountId, Long>? {
            if (!id.startsWith(ALBUM_PREFIX)) return null
            val rest = id.removePrefix(ALBUM_PREFIX)
            val album = rest.substringAfterLast('/', "").toLongOrNull() ?: return null
            val account = rest.substringBeforeLast('/', "").takeIf(String::isNotEmpty) ?: return null
            return AccountId(account) to album
        }
    }
}
