/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.organize

import com.nextcloud.photos.core.domain.organize.DateAdjustment
import com.nextcloud.photos.core.domain.organize.GeoTagger
import com.nextcloud.photos.core.domain.organize.GeoTrack
import com.nextcloud.photos.core.domain.organize.PhotoCapture
import com.nextcloud.photos.core.domain.organize.RenameItem
import com.nextcloud.photos.core.domain.organize.RenamePattern
import com.nextcloud.photos.core.domain.organize.TrackPhoto
import com.nextcloud.photos.core.domain.timeline.Capture
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MetadataEdit
import com.nextcloud.photos.core.model.MetadataEditMode
import com.nextcloud.photos.core.model.MetadataEditResult
import com.nextcloud.photos.core.model.MetadataEditing
import com.nextcloud.photos.core.model.MetadataProblem
import com.nextcloud.photos.core.model.Places
import java.time.LocalDateTime
import java.time.ZoneId

/** A photo in the sheet: what the index knows about it, and why it can't be changed (null: it can). */
data class EditablePhoto(
    val item: MediaItem,
    val photo: PhotoCapture,
    val problem: MetadataProblem? = null,
    /** The camera's name ("Nikon D700") where the index has its EXIF, for `{camera}`. */
    val camera: String? = null,
) {
    val hasLocation: Boolean get() = item.latitude != null && item.longitude != null

    /** The rename tab may rename it (SPEC §7.16, as iOS `canRename`). */
    val renamable: Boolean get() = MetadataEditing.canRename(item)

    /** The photo as the GPS track tab matches it: by the instant it was taken. */
    fun trackPhoto(zone: ZoneId) = TrackPhoto(item.fileId, photo.capture(zone).instant, item.latitude, item.longitude)
}

/**
 * The date tab (as iOS `DateFixForm`): shift by days, hours and minutes, or set the first photo to a wall-clock time
 * (the others follow); and, optionally, the time zone the photos were taken in.
 */
data class DateForm(
    val setFirst: Boolean = false,
    val days: Int = 0,
    val hours: Int = 0,
    val minutes: Int = 0,
    /** The wall-clock time the first photo gets; null until the photos are loaded. */
    val first: LocalDateTime? = null,
    /** The zone id of "Taken in another time zone"; null keeps the zones. */
    val zone: String? = null,
) {
    companion object {
        const val MAX_DAYS = 3650
        const val MAX_HOURS = 48
        const val MAX_MINUTES = 59
    }
}

/**
 * The place tab (as iOS `LocationFixForm`): one position for all, or remove it; optionally only where there is none.
 */
data class PlaceForm(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val remove: Boolean = false,
    val onlyMissing: Boolean = false,
)

/**
 * A place found by name for the place tab: from the library ([photos] of the user's photos there, [countryCode]) or
 * from the device's location service ([detail]: the address or region).
 */
data class PlaceResult(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val detail: String? = null,
    val countryCode: String? = null,
    val photos: Int? = null,
)

/**
 * "Search for a place" of the place tab (as iOS `LocationFixForm`): the library's places match while typing (nothing
 * is sent); searching asks the device's location service too, where it has one ([online]).
 */
data class PlaceSearch(
    val query: String = "",
    val known: List<PlaceResult> = emptyList(),
    val found: List<PlaceResult> = emptyList(),
    val online: Boolean = false,
    val searching: Boolean = false,
    /** The location service was asked for [query] and found nothing. */
    val nothingFound: Boolean = false,
    /** The location service could not be asked (offline, or it failed). */
    val failed: Boolean = false,
)

/** The rename tab (as iOS `RenameFixForm`): a pattern with tokens and the counter's first value. */
data class RenameForm(val pattern: String = RenamePattern.DEFAULT, val start: Int = 1)

/**
 * The GPS track tab (as iOS `TrackGeotagForm`): the track read from GPX or KML files, the camera clock's correction in
 * minutes (the suggestion: the correction that puts the most photos on the track), the largest time difference, and
 * only photos without a location (default).
 */
data class TrackForm(
    val track: GeoTrack? = null,
    val fileNames: List<String> = emptyList(),
    /** Files without a track with times. */
    val unreadable: List<String> = emptyList(),
    val offsetMinutes: Int = 0,
    val suggestedMinutes: Int? = null,
    val toleranceMinutes: Int = DEFAULT_TOLERANCE_MINUTES,
    val onlyMissing: Boolean = true,
) {
    companion object {
        const val DEFAULT_TOLERANCE_MINUTES = 5

        /** iOS's choices for the largest time difference. */
        val TOLERANCES = listOf(1, 2, 5, 15, 30, 60)

        /** ±14 hours in quarter hours. */
        const val MAX_OFFSET_MINUTES = 14 * 60
        const val OFFSET_STEP_MINUTES = 15
    }
}

/** A file chosen for the GPS track tab: its name and content. */
class TrackFile(val name: String, val bytes: ByteArray)

/** How far a batch change got: done of total. */
data class EditProgress(val done: Int, val total: Int)

/** The metadata sheet (SPEC §7.16, as iOS `BatchFixSheet`). */
data class MetadataEditUiState(
    val loaded: Boolean = false,
    val mode: MetadataEditMode = MetadataEditMode.DATE,
    /** The photos, oldest first. */
    val photos: List<EditablePhoto> = emptyList(),
    /** The server has no metadata editing: changes go into the files as new versions. */
    val writesIntoFiles: Boolean = false,
    val date: DateForm = DateForm(),
    val place: PlaceForm = PlaceForm(),
    val placeSearch: PlaceSearch = PlaceSearch(),
    val rename: RenameForm = RenameForm(),
    val track: TrackForm = TrackForm(),
    /** The names of the files in the photos' folders as the index knows them, by folder. */
    val existingNames: Map<String, Set<String>> = emptyMap(),
    val progress: EditProgress? = null,
    val result: MetadataEditResult? = null,
    val undoing: Boolean = false,
    /** This device's time zone: photos without an offset show their time in it. */
    val deviceZone: ZoneId = ZoneId.systemDefault(),
) {
    val editable: List<EditablePhoto> get() = photos.filter { it.problem == null }

    val located: List<EditablePhoto> get() = photos.filter { it.hasLocation }

    /** The photos the place tab changes. */
    val placeTargets: List<EditablePhoto>
        get() = when {
            place.remove -> editable.filter { it.hasLocation }
            place.onlyMissing -> editable.filterNot { it.hasLocation }
            else -> editable
        }

    /** How many of the photos the current tab would skip, and why it is said under the tab. */
    val skipped: Int
        get() = if (mode ==
            MetadataEditMode.RENAME
        ) {
            photos.count { !it.renamable }
        } else {
            photos.count { it.problem != null }
        }

    /** The rename tab's new names by file id, only those that differ from the name now. */
    val newNames: Map<Long, String>
        get() {
            val renamable = photos.filter { it.renamable }
            val names = RenamePattern(rename.pattern, rename.start)
                .names(renamable.map { it.renameItem(deviceZone) }, existingNames)
            val current = renamable.associate { it.item.fileId to it.item.name }
            return names.filter { (id, name) -> current[id] != name }
        }

    /** Apply has something to do on the current tab. */
    val hasChanges: Boolean get() = if (mode == MetadataEditMode.RENAME) newNames.isNotEmpty() else edits.isNotEmpty()

    val zone: ZoneId? get() = date.zone?.let { runCatching { ZoneId.of(it) }.getOrNull() }

    /** The date tab's change. */
    val adjustment: DateAdjustment
        get() {
            val first = photos.firstOrNull()?.photo
            val target = date.first
            return if (date.setFirst && first != null && target != null) {
                DateAdjustment.settingFirst(first, target, deviceZone, zone)
            } else {
                DateAdjustment(
                    shift =
                        date.days * SECONDS_PER_DAY + date.hours * SECONDS_PER_HOUR + date.minutes * SECONDS_PER_MINUTE,
                    zone = zone,
                )
            }
        }

    /** The edits Apply sends for the current tab. */
    val edits: List<MetadataEdit>
        get() = when (mode) {
            MetadataEditMode.DATE -> adjustment.let { change ->
                editable.mapNotNull { change.edit(it.photo, deviceZone) }
            }

            MetadataEditMode.PLACE -> placeEdits()

            MetadataEditMode.RENAME -> emptyList()

            MetadataEditMode.TRACK -> trackMatches.map {
                MetadataEdit(it.fileId, latitude = it.latitude, longitude = it.longitude)
            }
        }

    /** The photos the track tab looks at: the ones that can be changed, without a location unless asked. */
    val trackPool: List<EditablePhoto>
        get() = if (track.onlyMissing) editable.filterNot { it.hasLocation } else editable

    /** Where the track puts the photos of [trackPool]. */
    val trackMatches: List<GeoTagger.Match>
        get() {
            val recorded = track.track ?: return emptyList()
            return GeoTagger.match(
                trackPool.map { it.trackPhoto(deviceZone) },
                recorded,
                offset = track.offsetMinutes * SECONDS_PER_MINUTE,
                tolerance = track.toleranceMinutes * SECONDS_PER_MINUTE,
            )
        }

    private fun placeEdits(): List<MetadataEdit> {
        val latitude = place.latitude
        val longitude = place.longitude
        return when {
            place.remove -> placeTargets.map { MetadataEdit(it.item.fileId, removeLocation = true) }

            latitude != null && longitude != null ->
                placeTargets.map { MetadataEdit(it.item.fileId, latitude = latitude, longitude = longitude) }

            else -> emptyList()
        }
    }

    /** What a photo shows before and after the date tab's change (null: no change). */
    fun preview(photo: EditablePhoto): Pair<Capture, Capture?> {
        val before = photo.photo.capture(deviceZone)
        val edit = adjustment.edit(photo.photo, deviceZone) ?: return before to null
        return before to Capture(edit.captureTime ?: before.instant, edit.captureOffset)
    }

    private fun EditablePhoto.renameItem(zone: ZoneId) = RenameItem(
        fileId = item.fileId,
        name = item.name,
        directory = item.path.substringBeforeLast('/', ""),
        instant = photo.capture(zone).instant,
        wallClock = photo.wallClock(zone),
        place = item.place,
        country = item.placeCountry?.let { runCatching { Places.countryName(it) }.getOrNull() },
        camera = camera,
    )

    private companion object {
        const val SECONDS_PER_DAY = 86_400L
        const val SECONDS_PER_HOUR = 3_600L
        const val SECONDS_PER_MINUTE = 60L
    }
}
