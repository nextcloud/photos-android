/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumCollaborator

/**
 * The albums other users shared with the user (SPEC §7.6 SH-3, iOS "Shared"), as cards after the own albums: the title
 * without the owner's id, the owner's avatar and name; the user's photos dropped onto a card go into that album
 * ([dropTarget], AL-4). Hidden while there are none.
 */
fun LazyGridScope.sharedAlbumsSection(
    state: AlbumsUiState,
    covers: AlbumCovers,
    actions: AlbumCardActions,
    selectedId: Long? = null,
    dropTarget: AlbumDropTarget = AlbumDropTarget.None,
    header: Boolean = true,
) {
    if (!state.available || state.shared.isEmpty()) return
    if (header) {
        item(key = "shared-albums-header", span = { GridItemSpan(maxLineSpan) }) {
            SectionTitle(stringResource(R.string.albums_shared_title))
        }
    }
    items(state.shared, key = { "shared-album-${it.id}" }) { album ->
        dropTarget.Wrap(album) { AlbumCard(album, covers, actions, selected = album.id == selectedId) }
    }
}

/** The title of a section of the Collections list, a heading for TalkBack. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier
            .fullWidthRow()
            .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

/**
 * On an album's cover: the owner of an album shared with the user (SH-3), or the people an own album is shared with,
 * at most [MAX_AVATARS], and a link glyph for its public link (SH-1, SH-2). Nothing for an album that is not shared.
 */
@Composable
internal fun AlbumPeople(
    album: Album,
    covers: AlbumCovers,
    modifier: Modifier = Modifier,
    size: Dp = AVATAR,
    describe: Boolean = true,
) {
    val owner = album.owner
    val people = album.collaborators.filter { it.type != AlbumCollaborator.Type.LINK }
    val link = album.collaborators.any { it.type == AlbumCollaborator.Type.LINK }
    if (owner == null && people.isEmpty() && !link) return
    val description = if (owner != null) {
        stringResource(R.string.albums_shared_by, owner.displayName)
    } else {
        val names = people.map { it.label.ifEmpty { it.id } } +
            listOfNotNull(stringResource(R.string.albums_public_link).takeIf { link })
        stringResource(R.string.albums_shared_with, names.joinToString())
    }
    Row(
        // Next to a line that names them already, the avatars say nothing more.
        modifier.clearAndSetSemantics { if (describe) contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(-size / OVERLAP),
    ) {
        if (owner != null) {
            Ringed(size) { covers.Avatar(owner.id, owner.displayName, Modifier.size(size)) }
        } else {
            people.take(MAX_AVATARS).forEach { person ->
                Ringed(size) {
                    if (person.type == AlbumCollaborator.Type.GROUP) {
                        GlyphAvatar(Icons.Outlined.Group, Modifier.size(size))
                    } else {
                        covers.Avatar(person.id, person.label.ifEmpty { person.id }, Modifier.size(size))
                    }
                }
            }
            if (link) Ringed(size) { GlyphAvatar(Icons.Outlined.Link, Modifier.size(size)) }
        }
    }
}

/** An avatar with a thin ring in the surface colour, so overlapping avatars stay apart on any photo. */
@Composable
private fun Ringed(size: Dp, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .border(RING, MaterialTheme.colorScheme.surface, CircleShape),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun GlyphAvatar(icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier) {
    Box(
        modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(GLYPH_PADDING),
        )
    }
}

/** A person's initials in a circle: until (or instead of) their avatar. */
@Composable
fun InitialsAvatar(displayName: String, modifier: Modifier = Modifier) {
    val initials = displayName.split(' ', '.', '_', '-').filter { it.isNotEmpty() }.take(2)
        .joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
    Box(
        modifier.clip(CircleShape).background(MaterialTheme.colorScheme.tertiaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            initials,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

private const val MAX_AVATARS = 3
private const val OVERLAP = 3
private val AVATAR = 24.dp
private val RING = 1.5.dp
private val GLYPH_PADDING = 4.dp
