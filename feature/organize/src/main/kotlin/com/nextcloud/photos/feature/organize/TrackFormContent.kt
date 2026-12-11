/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.organize

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.domain.organize.GeoTagger
import com.nextcloud.photos.core.domain.organize.GeoTrack
import com.nextcloud.photos.core.logging.PhotosLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs

/** The GPS track tab (SPEC §7.16, as iOS `TrackGeotagForm`, §16.4.3). */
internal fun LazyListScope.trackForm(state: MetadataEditUiState, actions: MetadataEditActions, map: TrackMap) {
    val form = state.track
    val track = form.track
    heading("track", R.string.organize_track)
    item(key = "track-file") { TrackFileRow(form, actions.onTrackFiles) }
    if (form.unreadable.isNotEmpty()) {
        item(key = "track-unreadable") {
            Text(
                stringResource(R.string.organize_track_unreadable, form.unreadable.joinToString(", ")),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
    footer("track-footer", R.string.organize_track_footer)
    if (track == null) return
    val matches = state.trackMatches
    item(key = "track-map") {
        val line = remember(track) { track.points.map { LatLng(it.latitude, it.longitude) } }
        map.Map(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(MAP_HEIGHT)
                .clip(MaterialTheme.shapes.medium),
            track = line,
            photos = matches.map { LatLng(it.latitude, it.longitude) },
        )
    }
    trackMatching(form, actions.onTrack)
    trackPhotos(state, matches)
}

/** The camera clock, its suggested correction, the largest time difference, and only photos without a location. */
private fun LazyListScope.trackMatching(form: TrackForm, onTrack: (TrackForm) -> Unit) {
    heading("matching", R.string.organize_track_matching)
    item(key = "track-offset") { OffsetRow(form, onTrack) }
    val suggested = form.suggestedMinutes
    if (suggested != null && suggested != form.offsetMinutes) {
        item(key = "track-suggested") {
            TextButton(
                onClick = { onTrack(form.copy(offsetMinutes = suggested)) },
                modifier = Modifier.padding(horizontal = 8.dp),
            ) { Text(stringResource(R.string.organize_track_use_suggestion, offsetText(suggested))) }
        }
    }
    item(key = "track-tolerance") { ToleranceRow(form, onTrack) }
    item(key = "track-only-missing") {
        ListItem(
            headlineContent = { Text(stringResource(R.string.organize_only_missing)) },
            trailingContent = {
                Switch(checked = form.onlyMissing, onCheckedChange = { onTrack(form.copy(onlyMissing = it)) })
            },
        )
    }
    footer("matching-footer", R.string.organize_track_matching_footer)
}

/** How many photos are on the track, and where each one goes. */
private fun LazyListScope.trackPhotos(state: MetadataEditUiState, matches: List<GeoTagger.Match>) {
    heading("track-photos", R.string.organize_track_photos)
    val pool = state.trackPool
    item(key = "track-count") {
        Text(
            pluralStringResource(R.plurals.organize_track_on_track, pool.size, matches.size, pool.size),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
    val byId = matches.associateBy { it.fileId }
    items(pool.take(PREVIEW_ROWS), key = { "track-${it.item.fileId}" }) { photo ->
        TrackPreviewRow(photo, byId[photo.item.fileId])
    }
    if (pool.size > PREVIEW_ROWS) item(key = "track-more") { MoreRow(pool.size - PREVIEW_ROWS) }
}

/** "Choose GPX or KML file…" (several at once make one track), and what was read. */
@Composable
private fun TrackFileRow(form: TrackForm, onFiles: (List<TrackFile>) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    // Phones and file providers seldom know the GPX or KML types: any file, and what is no track says so.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch { onFiles(withContext(Dispatchers.IO) { uris.mapNotNull { resolver.trackFile(it) } }) }
    }
    val track = form.track
    Column(Modifier.padding(horizontal = 16.dp)) {
        FilledTonalButton(onClick = { picker.launch(arrayOf("*/*")) }) {
            Icon(Icons.Outlined.FileOpen, contentDescription = null)
            Text(
                stringResource(
                    if (track ==
                        null
                    ) {
                        R.string.organize_track_choose
                    } else {
                        R.string.organize_track_choose_other
                    },
                ),
                Modifier.padding(start = 8.dp),
            )
        }
        val start = track?.start
        val end = track?.end
        if (track != null && start != null && end != null) {
            Text(
                form.fileNames.joinToString(", ") + "\n" + pluralStringResource(
                    R.plurals.organize_track_points,
                    track.points.size,
                    track.points.size,
                    DATE_TIME.format(Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault())),
                    TIME.format(Instant.ofEpochMilli(end).atZone(ZoneId.systemDefault())),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/** The camera clock's correction, ±14 hours in quarter hours. */
@Composable
private fun OffsetRow(form: TrackForm, onTrack: (TrackForm) -> Unit) {
    val name = stringResource(R.string.organize_camera_clock)
    val max = TrackForm.MAX_OFFSET_MINUTES
    val step = TrackForm.OFFSET_STEP_MINUTES
    ListItem(
        headlineContent = { Text(name) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { onTrack(form.copy(offsetMinutes = (form.offsetMinutes - step).coerceAtLeast(-max))) },
                    enabled = form.offsetMinutes > -max,
                ) { Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.organize_decrease, name)) }
                Text(
                    offsetText(form.offsetMinutes),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(min = OFFSET_WIDTH),
                )
                IconButton(
                    onClick = { onTrack(form.copy(offsetMinutes = (form.offsetMinutes + step).coerceAtMost(max))) },
                    enabled = form.offsetMinutes < max,
                ) { Icon(Icons.Default.Add, contentDescription = stringResource(R.string.organize_increase, name)) }
            }
        },
    )
}

/** The largest time difference between a photo and the track: 1, 2, 5, 15, 30 or 60 minutes. */
@Composable
private fun ToleranceRow(form: TrackForm, onTrack: (TrackForm) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(stringResource(R.string.organize_track_tolerance), style = MaterialTheme.typography.bodyLarge)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TrackForm.TOLERANCES.forEach { minutes ->
                FilterChip(
                    selected = form.toleranceMinutes == minutes,
                    onClick = { onTrack(form.copy(toleranceMinutes = minutes)) },
                    label = { Text(stringResource(R.string.organize_minutes_short, minutes)) },
                )
            }
        }
    }
}

/** A photo and where the track puts it ("48.05000, 11.10000 · 12 s"), or that it is not on the track. */
@Composable
private fun TrackPreviewRow(photo: EditablePhoto, match: GeoTagger.Match?) {
    ListItem(
        headlineContent = { Text(photo.item.name, maxLines = 1) },
        supportingContent = {
            if (match != null) {
                Text(
                    stringResource(
                        R.string.organize_track_match,
                        Coordinates.format(match.latitude, match.longitude),
                        match.distance,
                    ),
                )
            } else {
                Text(stringResource(R.string.organize_track_not_on), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

/** "Correct", "+2 h", "−30 min", "+5 h 45 min". */
@Composable
internal fun offsetText(minutes: Int): String {
    if (minutes == 0) return stringResource(R.string.organize_track_clock_correct)
    val sign = if (minutes > 0) "+" else "−"
    val hours = abs(minutes) / MINUTES_PER_HOUR
    val rest = abs(minutes) % MINUTES_PER_HOUR
    return when {
        hours == 0 -> stringResource(R.string.organize_offset_minutes, sign, rest)
        rest == 0 -> stringResource(R.string.organize_offset_hours, sign, hours)
        else -> stringResource(R.string.organize_offset_hours_minutes, sign, hours, rest)
    }
}

/** The name and content of a chosen file; null when it can't be read or is too large for a track. */
private fun ContentResolver.trackFile(uri: Uri): TrackFile? = try {
    val name = query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    } ?: uri.lastPathSegment.orEmpty()
    openInputStream(uri)?.use { input -> input.readAtMost(MAX_TRACK_BYTES)?.let { TrackFile(name, it) } }
} catch (e: IOException) {
    PhotosLog.w("TrackForm", "A track file could not be read", e)
    null
} catch (e: SecurityException) {
    PhotosLog.w("TrackForm", "A track file could not be read", e)
    null
}

/** The whole stream, or null when it is longer than [limit] bytes. */
private fun InputStream.readAtMost(limit: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(BUFFER_BYTES)
    var read = read(buffer)
    while (read >= 0 && out.size() <= limit) {
        out.write(buffer, 0, read)
        read = read(buffer)
    }
    return if (out.size() > limit) null else out.toByteArray()
}

private val DATE_TIME: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(Locale.getDefault())
private val TIME: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(
    FormatStyle.SHORT,
).withLocale(Locale.getDefault())
private val MAP_HEIGHT = 280.dp
private val OFFSET_WIDTH = 96.dp
private const val PREVIEW_ROWS = 40
private const val MINUTES_PER_HOUR = 60
private const val MAX_TRACK_BYTES = 50 * 1024 * 1024
private const val BUFFER_BYTES = 64 * 1024
