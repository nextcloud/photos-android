/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.model.MediaItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Info pane (SPEC §7.4) as a bottom sheet: date, name, folder, dimensions, size, type, place, location, caption.
 * EXIF details (camera, lens, exposure), the map, people, tags and comments come with their milestones.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfoSheet(item: MediaItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val date = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.FULL, FormatStyle.SHORT)
        .format(Instant.ofEpochSecond(item.captureTime).atZone(ZoneId.systemDefault()))
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.info_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(16.dp),
            )
            Row(R.string.info_taken, date)
            Row(R.string.info_name, item.name)
            Row(R.string.info_folder, item.path.substringBeforeLast('/').ifEmpty { "/" })
            if (item.width != null && item.height != null) {
                val megapixels = String.format(Locale.getDefault(), "%.1f", item.width!! * item.height!! / MEGA)
                Row(
                    R.string.info_size,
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
    }
}

@Composable
private fun Row(label: Int, value: String) {
    ListItem(overlineContent = { Text(stringResource(label)) }, headlineContent = { Text(value) })
}

private const val MEGA = 1_000_000.0
