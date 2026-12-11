/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * Where a face is in a photo, as fractions (0 to 1) of the photo's width and height from its top left corner (as the
 * Recognize app stores it).
 */
data class FaceBox(val x: Double, val y: Double, val width: Double, val height: Double)

/**
 * A person the Recognize app found in the user's photos (SPEC §7.9, PE-1…PE-5, as iOS §7.9).
 *
 * @param id Recognize's cluster id; stays the same when the person is renamed
 * @param name what addresses the person on the server: its name, or the cluster id while it has none ([unnamed])
 * @param count how many faces of the person the server counts
 * @param cover the photo of the person's cover and [coverBox], the face on it
 * @param hidden hidden on this device (Recognize has no way to hide a person, as iOS)
 */
data class Person(
    val id: Long,
    val name: String,
    val count: Int = 0,
    val cover: PersonCover? = null,
    val hidden: Boolean = false,
) {
    /** Recognize names a person without a name by its numeric id; names cannot be all digits. */
    val unnamed: Boolean get() = People.isUnnamed(name)
}

/**
 * A face in one photo (the info pane's People, as iOS `FaceDetection`): the person it belongs to ([personId], null for
 * nobody), their [name] (null while unnamed or nobody's) and where it is.
 */
data class PhotoFace(val personId: Long?, val name: String?, val box: FaceBox)

/**
 * The photo on a person's card, cropped to [box], the face (PE-2); [etag] is empty and [width] and [height] are null
 * while the photo is not known on the device.
 */
data class PersonCover(
    val fileId: Long,
    val etag: String,
    val box: FaceBox? = null,
    val width: Int? = null,
    val height: Int? = null,
) {
    /** The part of the photo the card shows; null while the photo's size is not known. */
    val crop: CoverCrop?
        get() {
            val w = width ?: return null
            val h = height ?: return null
            return People.coverCrop(box, w, h)
        }
}

/** Why the people cannot be shown (PE-1). */
enum class PeopleProblem {
    /** The server needs a Recognize API key and gave none that works ("doesn't allow apps to access people yet"). */
    NO_ACCESS,
}

/** Names and covers of people (SPEC §7.9, as iOS `PeopleNames` and `useFaceCover`). */
object People {
    /** Around the face, the cover shows this much more of the photo (the Photos web app's margin factor). */
    const val COVER_MARGIN = 1.4

    /**
     * Stands for the faces Recognize put in no cluster ("Unassigned faces", PE-4) where a person's id goes: in the
     * person's grid and the stored faces. Recognize's cluster ids are positive.
     */
    const val UNASSIGNED_ID = -1L

    /** Unnamed people come with their numeric id as name. */
    fun isUnnamed(name: String): Boolean = name.isNotEmpty() && name.all(Char::isDigit)

    /** Why a name cannot be given, or null when it can. */
    fun problem(name: String, people: List<Person>, current: Person? = null): NameProblem? {
        val trimmed = name.trim()
        return when {
            trimmed.isEmpty() -> NameProblem.EMPTY
            isUnnamed(trimmed) -> NameProblem.DIGITS
            trimmed.contains('/') -> NameProblem.SLASH
            people.any { it.id != current?.id && it.name.equals(trimmed, ignoreCase = true) } -> NameProblem.TAKEN
            else -> null
        }
    }

    /** The list of the People screen: the people with most faces first, named before unnamed at the same count. */
    fun sorted(people: List<Person>): List<Person> =
        people.sortedWith(compareByDescending<Person> { it.count }.thenBy { it.unnamed }.thenBy { it.name.lowercase() })

    /**
     * The part of a photo of [width] × [height] pixels that the cover of [box] shows: a square around the face,
     * [COVER_MARGIN] times its larger side, moved into the photo where it would stick out; fractions of the photo's
     * width and height (left, top, right, bottom). The whole photo's centre square without a face.
     */
    fun coverCrop(box: FaceBox?, width: Int, height: Int): CoverCrop {
        if (width <= 0 || height <= 0) return CoverCrop(0.0, 0.0, 1.0, 1.0)
        val w = width.toDouble()
        val h = height.toDouble()
        val side: Double
        val centerX: Double
        val centerY: Double
        if (box == null) {
            side = minOf(w, h)
            centerX = w / 2
            centerY = h / 2
        } else {
            side = minOf(maxOf(box.width * w, box.height * h) * COVER_MARGIN, w, h)
            centerX = (box.x + box.width / 2) * w
            centerY = (box.y + box.height / 2) * h
        }
        val left = (centerX - side / 2).coerceIn(0.0, w - side)
        val top = (centerY - side / 2).coerceIn(0.0, h - side)
        return CoverCrop(left / w, top / h, (left + side) / w, (top + side) / h)
    }
}

/** A part of a photo as fractions of its width and height. */
data class CoverCrop(val left: Double, val top: Double, val right: Double, val bottom: Double)

/** Why a person's name is refused before it is sent (as iOS). */
enum class NameProblem { EMPTY, DIGITS, SLASH, TAKEN }
