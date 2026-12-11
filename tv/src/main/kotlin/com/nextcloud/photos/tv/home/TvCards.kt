/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.ui.memories.MemoryText
import com.nextcloud.photos.core.ui.memories.memoryTitle
import com.nextcloud.photos.tv.R
import com.nextcloud.photos.tv.images.LocalTvImages
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** A memory: its cover in 16:9 with the title and dates on it (as iOS's memory cards). */
@Composable
fun MemoryCard(memory: Memory, onClick: () -> Unit) {
    val dates = MemoryText.dateLine(LocalResources.current, memory, LocalConfiguration.current.locales[0])
    Card(onClick = onClick, modifier = Modifier.width(MEMORY_WIDTH.dp).aspectRatio(WIDE)) {
        Box(Modifier.fillMaxSize()) {
            LocalTvImages.current.Preview(
                memory.cover,
                memory.coverEtag,
                memory.coverBlurHash,
                COVER_PIXELS,
                ContentScale.Crop,
                Modifier.fillMaxSize(),
            )
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = SHADE))))
                    .padding(16.dp),
            ) {
                Text(
                    memoryTitle(memory),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                )
                dates?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White, maxLines = 1) }
            }
        }
    }
}

/** A photo or video of a shelf or grid ([fill]s its cell); videos say how long they are, favourites have a heart. */
@Composable
fun PhotoCard(photo: TimelineEntry, fill: Boolean = false, onClick: () -> Unit) {
    val size = if (fill) Modifier.fillMaxWidth() else Modifier.width(PHOTO_WIDTH.dp)
    val description = photoDescription(photo)
    Card(onClick = onClick, modifier = size.aspectRatio(WIDE).semantics { contentDescription = description }) {
        // TalkBack reads the card's description, not the badge's symbols (SPEC §6.5).
        Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            LocalTvImages.current.Preview(
                photo.fileId,
                photo.etag,
                photo.blurHash,
                COVER_PIXELS,
                ContentScale.Crop,
                Modifier.fillMaxSize(),
            )
            val badge = listOfNotNull(
                "♥".takeIf { photo.favorite },
                photo.durationMs?.takeIf { photo.kind == MediaKind.VIDEO }?.let(::duration),
            ).joinToString("  ")
            if (badge.isNotEmpty()) {
                Text(
                    badge,
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .background(Color.Black.copy(alpha = SHADE))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/** An album: its cover, name and number of photos. */
@Composable
fun AlbumCard(album: Album, onClick: () -> Unit) {
    val count = pluralStringResource(R.plurals.tv_album_count, album.itemCount, album.itemCount)
    // The focusable card carries the name and count for TalkBack; the texts under it are for the eyes (SPEC §6.5).
    val description = stringResource(R.string.tv_album_card, album.name, count)
    Column(Modifier.width(ALBUM_WIDTH.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).semantics { contentDescription = description },
        ) {
            val cover = album.cover
            if (cover != null) {
                LocalTvImages.current.Preview(
                    cover.fileId,
                    cover.etag,
                    cover.blurHash,
                    COVER_PIXELS,
                    ContentScale.Crop,
                    Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
            }
        }
        Column(Modifier.clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                album.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(count, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** TalkBack label of a photo card: "Photo, 3 March 2025, favourite", "Video, 0:42, 3 March 2025" (SPEC §6.5). */
@Composable
private fun photoDescription(photo: TimelineEntry): String {
    val resources = LocalResources.current
    val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)
        .format(Instant.ofEpochSecond(photo.captureTime).atZone(ZoneId.systemDefault()))
    val length = photo.durationMs?.takeIf { photo.kind == MediaKind.VIDEO }?.let(::duration)
    val text = when {
        length != null -> resources.getString(R.string.tv_card_video_duration, length, date)
        photo.kind == MediaKind.VIDEO -> resources.getString(R.string.tv_card_video, date)
        else -> resources.getString(R.string.tv_card_photo, date)
    }
    return if (photo.favorite) resources.getString(R.string.tv_card_favorite, text) else text
}

private fun duration(millis: Long): String {
    val seconds = millis / MILLIS
    return "%d:%02d".format(seconds / MINUTE, seconds % MINUTE)
}

private const val WIDE = 16f / 9f
private const val MEMORY_WIDTH = 400
private const val PHOTO_WIDTH = 280
private const val ALBUM_WIDTH = 196
private const val COVER_PIXELS = 512
private const val SHADE = 0.6f
private const val MILLIS = 1000
private const val MINUTE = 60
