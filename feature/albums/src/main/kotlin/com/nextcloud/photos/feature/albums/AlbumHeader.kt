/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumCollaborator

/**
 * The top of an open album (AL-2, as iOS's album hero): its cover, the dates of its photos, how many there are, its
 * place, who it is shared with with their avatars (shown only; sharing is changed in the share sheet, SH-1) or who
 * shared it with the user (SH-3), and its description (AL-3, Photos with the extended API). A long description opens
 * on a tap.
 */
@Composable
fun AlbumHeader(album: Album, covers: AlbumCovers, modifier: Modifier = Modifier) {
    val people = album.collaborators.filter { it.type != AlbumCollaborator.Type.LINK }
    val publicLink = album.collaborators.any { it.type == AlbumCollaborator.Type.LINK }
    val sharedWith = people.map { it.label.ifEmpty { it.id } }
    val context = LocalContext.current
    val dates = remember(album.dateStart, album.dateEnd) { fullDateRange(context, album.dateStart, album.dateEnd) }
    val count = pluralStringResource(R.plurals.albums_items, album.itemCount, album.itemCount)
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AlbumCoverBox(album.cover, covers, modifier = Modifier.width(COVER_SIZE), offline = album.availableOffline)
            Column(
                Modifier.weight(1f).padding(start = 16.dp).semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    dates ?: count,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (dates != null) {
                    Text(
                        count,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (album.location.isNotEmpty()) HeaderLine(Icons.Outlined.Place, album.location)
                // Smart filters (AL-6): the photos they pull in stay in the album.
                if (!album.filters.isEmpty) {
                    val locale = LocalConfiguration.current.locales[0]
                    val parts = album.filters.dateRanges.map { dateRange(it, locale) } + album.filters.places +
                        album.filters.names.map { "“$it”" } + album.filters.tags
                    HeaderLine(
                        Icons.Outlined.FilterAlt,
                        stringResource(R.string.album_filters_header, parts.joinToString(" · ")),
                    )
                }
                val owner = album.owner
                val shared =
                    sharedWith + listOfNotNull(stringResource(R.string.albums_public_link).takeIf { publicLink })
                when {
                    owner != null -> PeopleLine(
                        album,
                        covers,
                        stringResource(R.string.albums_shared_by, owner.displayName),
                    )

                    shared.isNotEmpty() ->
                        PeopleLine(album, covers, stringResource(R.string.albums_shared_with, shared.joinToString()))
                }
            }
        }
        if (album.description.isNotEmpty()) Description(album.description)
    }
}

/** Who shared the album or who it is shared with: their avatars and names (SH-1, SH-3). */
@Composable
private fun PeopleLine(album: Album, covers: AlbumCovers, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AlbumPeople(album, covers, size = HEADER_AVATAR, describe = false)
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun HeaderLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(LINE_ICON),
        )
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

@Composable
private fun Description(text: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = if (expanded) Int.MAX_VALUE else DESCRIPTION_LINES,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().animateContentSize().clickable { expanded = !expanded },
    )
}

/** "3 Mar – 21 Jun 2025": the first and last day of the album's photos, in the device's language. */
internal fun fullDateRange(context: Context, start: Long?, end: Long?): String? {
    val from = start ?: end ?: return null
    val to = end ?: from
    val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR
    return DateUtils.formatDateRange(context, from * MILLIS, to * MILLIS + 1, flags)
}

private const val MILLIS = 1000L
private const val DESCRIPTION_LINES = 3
private val COVER_SIZE = 104.dp
private val LINE_ICON = 16.dp
private val HEADER_AVATAR = 28.dp
