/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.albums

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The user's choice for one album's cover (AL-7, as iOS `AlbumLook`, SPEC §11): which photo, and how iOS draws it
 * ([effect]: "automatic", "still" or "depth"; this app shows every cover still, and keeps the value as it is).
 * [extra] holds the fields this app does not know, so writing never drops what a newer app version added.
 *
 * @param cover the photo chosen as cover; null for the album's own cover (the server's pick or its newest photo)
 * @param updated when it was chosen; between two devices the later choice wins, album by album
 */
data class AlbumLook(
    val cover: Long? = null,
    val effect: String = AUTOMATIC,
    val updated: Instant = Instant.EPOCH,
    val extra: JsonObject = EMPTY,
) {
    /** Nothing chosen: the album looks as it would without the file. */
    val isDefault: Boolean get() = cover == null && effect == AUTOMATIC

    internal fun toJson(): JsonObject {
        val fields = extra.toMutableMap()
        cover?.let { fields[COVER] = JsonPrimitive(it) }
        fields[EFFECT] = JsonPrimitive(effect)
        fields[UPDATED] = JsonPrimitive(AlbumLookBook.formatTime(updated))
        return JsonObject(fields.toSortedMap())
    }

    companion object {
        const val AUTOMATIC = "automatic"
        private const val COVER = "cover"
        private const val EFFECT = "effect"
        private const val UPDATED = "updated"
        private val EMPTY = JsonObject(emptyMap())

        /** Tolerant, as iOS: a missing time is the oldest, a missing effect "automatic". */
        internal fun fromJson(json: JsonObject) = AlbumLook(
            cover = (json[COVER] as? JsonPrimitive)?.longOrNull,
            effect = (json[EFFECT] as? JsonPrimitive)?.contentOrNull ?: AUTOMATIC,
            updated = (json[UPDATED] as? JsonPrimitive)?.contentOrNull?.let(AlbumLookBook::parseTime) ?: Instant.EPOCH,
            extra = JsonObject(json - setOf(COVER, EFFECT, UPDATED)),
        )
    }
}

/**
 * All albums' cover choices of one account: the content of `/.nextcloud-photos/album-covers.json` in the user's files,
 * shared with the iOS app (SPEC §11, iOS §16.8.2 `AlbumLookBook`).
 *
 * ```json
 * { "version": 1,
 *   "albums": { "own:Lisbon 2025": { "cover": 4711, "effect": "depth", "updated": "2026-11-25T10:00:00Z" } } }
 * ```
 * Keys are `<kind>:<DAV name>` ([ownKey] for own albums). A choice that is reset is kept as a default entry with its
 * time, so the reset reaches the other devices too. Unknown fields, at the top and in entries, are kept.
 */
data class AlbumLookBook(
    val version: Int = CURRENT_VERSION,
    val albums: Map<String, AlbumLook> = emptyMap(),
    private val extra: JsonObject = JsonObject(emptyMap()),
) {
    /** The choice for [albumId], null when there is none (or it was reset). */
    fun look(albumId: String): AlbumLook? = albums[albumId]?.takeUnless { it.isDefault }

    fun with(albumId: String, look: AlbumLook) = copy(albums = albums + (albumId to look))

    /**
     * [albumId] shows [cover] (null: the album's own cover again), chosen at [now]; what else the entry has (the iOS
     * effect, unknown fields) stays.
     */
    fun choose(albumId: String, cover: Long?, now: Instant): AlbumLookBook {
        val old = albums[albumId] ?: AlbumLook()
        return with(albumId, old.copy(cover = cover, updated = now.truncatedTo(ChronoUnit.SECONDS)))
    }

    /** An album was renamed: its choice follows it, and the old name gets a reset entry (as iOS). */
    fun rename(from: String, to: String, now: Instant): AlbumLookBook {
        val look = albums[from] ?: return this
        if (from == to) return this
        val time = now.truncatedTo(ChronoUnit.SECONDS)
        return copy(albums = albums + (to to look.copy(updated = time)) + (from to AlbumLook(updated = time)))
    }

    /** The choices of both books, album by album the later one (this book's on a tie). */
    fun merged(other: AlbumLookBook): AlbumLookBook {
        val result = albums.toMutableMap()
        other.albums.forEach { (id, theirs) ->
            val ours = albums[id]
            if (ours == null || ours.updated < theirs.updated) result[id] = theirs
        }
        return AlbumLookBook(maxOf(version, other.version), result, JsonObject(other.extra + extra))
    }

    /** Stable output (sorted keys), so two devices writing the same choices write the same file. */
    fun encode(): String {
        val root = extra + mapOf(
            VERSION to JsonPrimitive(version),
            ALBUMS to JsonObject(albums.mapValues { it.value.toJson() }.toSortedMap()),
        )
        return json.encodeToString(JsonElement.serializer(), JsonObject(root.toSortedMap()))
    }

    companion object {
        const val FOLDER = "/.nextcloud-photos"
        const val PATH = "$FOLDER/album-covers.json"
        const val CURRENT_VERSION = 1
        private const val VERSION = "version"
        private const val ALBUMS = "albums"

        @OptIn(ExperimentalSerializationApi::class)
        private val json = Json {
            prettyPrint = true
            prettyPrintIndent = "  "
        }

        /** The key of an own album named [name] (its DAV name), as iOS `Album.id`. */
        fun ownKey(name: String) = "own:$name"

        /** Reads the file; null when it is not JSON of this shape (then it must not be overwritten). */
        fun decode(text: String): AlbumLookBook? {
            val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
            val albums = when (val element = root[ALBUMS]) {
                null, JsonNull -> emptyMap()

                is JsonObject -> element.mapNotNull { (id, look) ->
                    (look as? JsonObject)?.let { id to AlbumLook.fromJson(it) }
                }.toMap()

                else -> return null
            }
            return AlbumLookBook(
                version = (root[VERSION] as? JsonPrimitive)?.intOrNull ?: CURRENT_VERSION,
                albums = albums,
                extra = JsonObject(root - setOf(VERSION, ALBUMS)),
            )
        }

        /** ISO 8601 in whole seconds, as Swift's `.iso8601` writes and reads it (it refuses fractions). */
        internal fun formatTime(time: Instant): String = time.truncatedTo(ChronoUnit.SECONDS).toString()

        internal fun parseTime(text: String): Instant? = runCatching { Instant.parse(text) }.getOrNull()
    }
}
