/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.domain.exif.ExifFormat
import com.nextcloud.photos.core.domain.exif.ExifParser
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.PhotoExif
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Info pane (SPEC §7.4) as a bottom sheet: date with the photo's time zone, camera details (camera, lens, focal length,
 * aperture, shutter, ISO, flash), name, folder, dimensions, size, type, place, location, caption. The map, people,
 * tags and comments come with their milestones.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfoSheet(item: MediaItem, exif: ExifState, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        InfoContent(item, exif)
    }
}

/** The pane's rows; the camera rows appear once the server answered. */
@Composable
fun InfoContent(item: MediaItem, exif: ExifState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val details = (exif as? ExifState.Loaded)?.exif ?: PhotoExif()
    Column(modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Text(
            stringResource(R.string.info_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(16.dp),
        )
        if (exif == ExifState.Loading && item.kind == MediaKind.IMAGE) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
        Row(R.string.info_taken, captureDate(item.captureTime, details))
        CameraRows(details)
        FileRows(item, context)
    }
}

/**
 * In the photo's own time zone when the camera wrote one ("… (UTC+02:00)"), else in this device's. The time is
 * corrected with the EXIF as in the timeline (TL-2): Nextcloud 33 reads the camera's wall-clock time as UTC.
 */
private fun captureDate(captureTime: Long, exif: PhotoExif): String {
    val formatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.FULL, FormatStyle.SHORT)
    val zone = ZoneId.systemDefault()
    val capture = CaptureTime.resolve(captureTime, exif.localTime, ExifParser.parseOffset(exif.offset), zone)
    val instant = Instant.ofEpochSecond(capture.instant)
    val offset = capture.offset ?: return formatter.format(instant.atZone(zone))
    return formatter.format(instant.atOffset(ZoneOffset.ofTotalSeconds(offset))) + " (UTC${exif.offset})"
}

@Composable
private fun CameraRows(exif: PhotoExif) {
    exif.camera?.let { Row(R.string.info_camera, it) }
    exif.lens?.let { Row(R.string.info_lens, it) }
    ExifFormat.exposure(exif)?.let { Row(R.string.info_exposure, it) }
    exif.flashFired?.let {
        Row(R.string.info_flash, stringResource(if (it) R.string.info_flash_fired else R.string.info_flash_off))
    }
}

@Composable
private fun FileRows(item: MediaItem, context: android.content.Context) {
    Row(R.string.info_name, item.name)
    Row(R.string.info_folder, item.path.substringBeforeLast('/').ifEmpty { "/" })
    if (item.width != null && item.height != null) {
        val megapixels = String.format(Locale.getDefault(), "%.1f", item.width!! * item.height!! / MEGA)
        Row(
            R.string.info_resolution,
            stringResource(R.string.info_dimensions, item.width!!, item.height!!, megapixels),
        )
    }
    Row(R.string.info_size, Formatter.formatFileSize(context, item.size))
    Row(R.string.info_type, item.mimeType)
    item.place?.let { place ->
        Row(R.string.info_place, listOfNotNull(place, item.placeCountry).joinToString(", "))
    }
    if (item.latitude != null && item.longitude != null) {
        Row(R.string.info_location, String.format(Locale.ROOT, "%.5f, %.5f", item.latitude, item.longitude))
    }
    item.caption?.let { Row(R.string.info_caption, it) }
}

@Composable
private fun Row(label: Int, value: String) {
    ListItem(overlineContent = { Text(stringResource(label)) }, headlineContent = { Text(value) })
}

private const val MEGA = 1_000_000.0
