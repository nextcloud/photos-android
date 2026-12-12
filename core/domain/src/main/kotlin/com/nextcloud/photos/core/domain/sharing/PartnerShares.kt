/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.sharing

import com.nextcloud.photos.core.model.PartnerFolder
import com.nextcloud.photos.core.model.PartnerPaths
import com.nextcloud.photos.core.model.PartnerSettings
import com.nextcloud.photos.core.model.ReceivedShare
import com.nextcloud.photos.core.model.TimelineEntry
import java.text.Collator

/** Partner sharing (SH-8), as photos-apple `PartnerTimelineModel` and `SyncEngine.partnerScopes`. */
object PartnerShares {
    private const val USER = 0
    private const val GROUP = 1
    private const val TEAM = 7

    /**
     * Folders shared with the user that can be added: by people, groups and Teams of this server (shares from other
     * servers are not searchable there), one per folder, by owner name.
     */
    fun folderShares(shares: List<ReceivedShare>): List<ReceivedShare> {
        val collator = Collator.getInstance()
        return shares
            .filter { it.isFolder && it.shareType in setOf(USER, GROUP, TEAM) && it.path.isNotEmpty() }
            .distinctBy { it.path }
            .sortedWith(compareBy(collator) { it.ownerDisplayName })
    }

    fun folder(share: ReceivedShare) = PartnerFolder(share.path, share.ownerId, share.ownerDisplayName)

    /**
     * Partner folders the timeline folders do not cover already: they are synced in addition. A folder below a
     * timeline folder only gets its badge.
     */
    fun extraRoots(settings: PartnerSettings, timelineFolders: List<String>): List<String> =
        settings.folders.map { it.path }.filter { folder -> timelineFolders.none { PartnerPaths.isBelow(folder, it) } }
            .distinct()

    /** Partner folders no longer shared with the user (or moved): they can only be removed. */
    fun stale(settings: PartnerSettings, shares: List<ReceivedShare>): List<PartnerFolder> {
        val shared = shares.map { it.path }.toSet()
        return settings.folders.filter { it.path !in shared }
    }

    /**
     * The Library with partner photos: marked with their partner's name, or left out while they are hidden
     * ([PartnerSettings.showInLibrary] off).
     */
    fun apply(entries: List<TimelineEntry>, settings: PartnerSettings): List<TimelineEntry> {
        if (settings.folders.isEmpty()) return entries
        return entries.mapNotNull { entry ->
            val partner = settings.partner(entry.path) ?: return@mapNotNull entry
            if (settings.showInLibrary) entry.copy(partner = partner.ownerDisplayName) else null
        }
    }
}
