/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.domain.exif.ExifFormat
import com.nextcloud.photos.core.domain.exif.ExifParser
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.FaceBox
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.MetadataEditMode
import com.nextcloud.photos.core.model.PhotoExif
import com.nextcloud.photos.core.model.PhotoFace
import com.nextcloud.photos.core.model.Tag
import com.nextcloud.photos.core.model.Tags
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Info pane (SPEC §7.4) as a bottom sheet: date with the photo's time zone, camera details (camera, lens, focal length,
 * aperture, shutter, ISO, flash), name, folder, dimensions, size, type, place, location, caption and tags (TG-2). The
 * people Recognize found in it (as iOS); comments come with their milestone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfoSheet(
    item: MediaItem,
    exif: ExifState,
    onDismiss: () -> Unit,
    tags: InfoTags? = null,
    edits: InfoEdits? = null,
    faces: List<PhotoFace> = emptyList(),
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        InfoContent(item, exif, tags = tags, edits = edits, faces = faces)
    }
}

/** Opens the date or place change for the photo (SPEC §7.16), where the user may change it. */
fun interface InfoEdits {
    fun edit(mode: MetadataEditMode)
}

/**
 * The photo's system tags in the info pane (SPEC §7.4, §7.10), where the server has tags; [onEdit] opens the tag picker
 * when the user may change the photo's tags.
 */
class InfoTags(val tags: List<Tag>, val onEdit: (() -> Unit)? = null)

/**
 * The viewer with the info pane beside the photo on expanded windows (SPEC §6.1, §7.4): [content] takes the rest of
 * the width; without [pane] it takes all of it.
 */
@Composable
fun ViewerInfoLayout(pane: (@Composable () -> Unit)?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxHeight()) { content() }
        if (pane != null) pane()
    }
}

/** The info pane as a side panel, with its own close button (the photo stays usable beside it). */
@Composable
fun InfoPane(
    item: MediaItem,
    exif: ExifState,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    tags: InfoTags? = null,
    edits: InfoEdits? = null,
    faces: List<PhotoFace> = emptyList(),
) {
    Surface(modifier.width(INFO_PANE_WIDTH).fillMaxHeight(), tonalElevation = 1.dp) {
        Box(Modifier.windowInsetsPadding(WindowInsets.systemBars.only(PANE_INSETS))) {
            InfoContent(item, exif, Modifier.fillMaxSize(), tags, edits, faces)
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.viewer_close_info))
            }
        }
    }
}

/** The pane's rows; the camera rows appear once the server answered. */
@Composable
fun InfoContent(
    item: MediaItem,
    exif: ExifState,
    modifier: Modifier = Modifier,
    tags: InfoTags? = null,
    edits: InfoEdits? = null,
    faces: List<PhotoFace> = emptyList(),
) {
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
        InfoRow(
            R.string.info_taken,
            captureDate(item.captureTime, details),
            action = edits?.let { { it.edit(MetadataEditMode.DATE) } }?.let { R.string.info_adjust_date to it },
        )
        CameraRows(details)
        FileRows(item, context, edits)
        if (faces.isNotEmpty()) FaceRow(item, faces)
        tags?.let { TagRows(it) }
    }
}

/** The photo's tags as labels, and "Edit tags" (or "Add tags" while it has none) where they can change. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagRows(tags: InfoTags) {
    val edit = tags.onEdit
    if (tags.tags.isEmpty() && edit == null) return
    ListItem(
        overlineContent = { Text(stringResource(R.string.info_tags)) },
        headlineContent = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                tags.tags.forEach { tag ->
                    SuggestionChip(
                        onClick = { edit?.invoke() },
                        enabled = edit != null,
                        label = { Text(tag.name) },
                        icon = {
                            Icon(
                                Icons.AutoMirrored.Outlined.Label,
                                contentDescription = null,
                                modifier = Modifier.size(SuggestionChipDefaults.IconSize),
                            )
                        },
                    )
                }
                if (edit != null) {
                    val label = if (tags.tags.isEmpty()) R.string.info_add_tags else R.string.info_edit_tags
                    TextButton(onClick = edit) { Text(stringResource(label)) }
                }
            }
        },
    )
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
    exif.camera?.let { InfoRow(R.string.info_camera, it) }
    exif.lens?.let { InfoRow(R.string.info_lens, it) }
    ExifFormat.exposure(exif)?.let { InfoRow(R.string.info_exposure, it) }
    exif.flashFired?.let {
        InfoRow(R.string.info_flash, stringResource(if (it) R.string.info_flash_fired else R.string.info_flash_off))
    }
}

@Composable
private fun FileRows(item: MediaItem, context: android.content.Context, edits: InfoEdits?) {
    InfoRow(R.string.info_name, item.name)
    // Others' photos in a shared album are not in the user's folders (SH-3).
    if (item.isInOwnFiles) InfoRow(R.string.info_folder, item.path.substringBeforeLast('/').ifEmpty { "/" })
    if (item.width != null && item.height != null) {
        val megapixels = String.format(
            LocalConfiguration.current.locales[0],
            "%.1f",
            item.width!! * item.height!! / MEGA,
        )
        InfoRow(
            R.string.info_resolution,
            stringResource(R.string.info_dimensions, item.width!!, item.height!!, megapixels),
        )
    }
    InfoRow(R.string.info_size, Formatter.formatFileSize(context, item.size))
    InfoRow(R.string.info_type, item.mimeType)
    item.place?.let { place ->
        InfoRow(R.string.info_place, listOfNotNull(place, item.placeCountry).joinToString(", "))
    }
    val latitude = item.latitude
    val longitude = item.longitude
    if (latitude != null && longitude != null) {
        InfoRow(R.string.info_location, String.format(Locale.ROOT, "%.5f, %.5f", latitude, longitude))
        // The photo's place on a map; a tap opens the map there (MP-2).
        LocalLocationMap.current?.Map(
            latitude,
            longitude,
            Modifier.padding(
                horizontal = 16.dp,
            ).fillMaxWidth().height(LOCATION_MAP_HEIGHT).clip(MaterialTheme.shapes.medium),
        )
    }
    edits?.let { edit ->
        val label = if (latitude != null &&
            longitude != null
        ) {
            R.string.info_change_location
        } else {
            R.string.info_add_location
        }
        TextButton(onClick = { edit.edit(MetadataEditMode.PLACE) }, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(stringResource(label))
        }
    }
    item.caption?.let { InfoRow(R.string.info_caption, it) }
}

/** A label and its value; [action] is a button after the value (its label and what it does). */
@Composable
private fun InfoRow(label: Int, value: String, action: Pair<Int, () -> Unit>? = null) {
    ListItem(
        overlineContent = { Text(stringResource(label)) },
        headlineContent = { Text(value) },
        trailingContent = action?.let { (text, onClick) ->
            { TextButton(onClick = onClick) { Text(stringResource(text)) } }
        },
    )
}

private const val MEGA = 1_000_000.0
private val LOCATION_MAP_HEIGHT = 160.dp

/**
 * The info pane's map of a photo's location (SPEC §7.4, MP-2): a map that does not move, with a pin; a tap opens the
 * map there. The app provides it (MapLibre does not run in the viewer's tests).
 */
fun interface LocationMap {
    @Composable
    fun Map(latitude: Double, longitude: Double, modifier: Modifier)
}

/**
 * A face cut from its photo, in a circle (the info pane's People): the app draws it with its image loader, as the
 * People view's face covers.
 */
fun interface FaceImage {
    @Composable
    fun Face(item: MediaItem, box: FaceBox, modifier: Modifier)
}

/** The [FaceImage] of the info pane; none: a person glyph. */
val LocalFaceImage = staticCompositionLocalOf<FaceImage?> { null }

/** The people in the photo (as iOS `InfoPanel`): each face in a circle with the name, "Unnamed person" without. */
@Composable
private fun FaceRow(item: MediaItem, faces: List<PhotoFace>) {
    val images = LocalFaceImage.current
    ListItem(
        overlineContent = { Text(stringResource(R.string.info_people)) },
        headlineContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp),
            ) {
                faces.forEach { face ->
                    val label = face.name ?: stringResource(R.string.info_unnamed_person)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(FACE_WIDTH).clearAndSetSemantics { contentDescription = label },
                    ) {
                        Box(
                            Modifier.size(FACE_SIZE).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (images != null) {
                                images.Face(item, face.box, Modifier.fillMaxSize())
                            } else {
                                Icon(Icons.Outlined.Person, contentDescription = null)
                            }
                        }
                        Text(
                            face.name.orEmpty(),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
    )
}

private val FACE_SIZE = 56.dp
private val FACE_WIDTH = 72.dp

/** The [LocationMap] of the viewer's info pane; none: the location as text only. */
val LocalLocationMap = staticCompositionLocalOf<LocationMap?> { null }
private val INFO_PANE_WIDTH = 360.dp
private val PANE_INSETS = WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom

/**
 * The info pane's tags (SPEC §7.10) where the server has them ([onEditTags] is null without): as known on the device,
 * read again from the server when the pane opens; editable on the user's own files they may change.
 */
@Composable
internal fun infoTags(item: MediaItem?, viewModel: ViewerViewModel, onEditTags: ((List<Long>) -> Unit)?): InfoTags? {
    if (item == null || onEditTags == null) return null
    LaunchedEffect(item.fileId) { viewModel.refreshTags(item) }
    val tags by remember(item.fileId) { viewModel.tags(item.fileId) }.collectAsState(initial = emptyList())
    val edit = if (Tags.canTag(item)) ({ onEditTags(listOf(item.fileId)) }) else null
    return InfoTags(tags, edit)
}
