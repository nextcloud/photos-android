/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.util.UUID

/**
 * A smart album (SR-5, as iOS `SmartAlbumDefinition`): a saved rule, shared with the iOS app and the user's other
 * devices through `/.nextcloud-photos/smart-albums.json`. [raw] is the record as last read or written, so fields of
 * other versions are kept when it is written again.
 */
class SmartAlbum private constructor(val raw: JsonObject) {
    val id: String get() = raw.string("id").orEmpty()
    val name: String get() = raw.string("name").orEmpty()
    val rule: SmartRule get() = raw["rule"]?.let(SmartRule::fromJson) ?: SmartRule.All(emptyList())

    /** `newestFirst` (default) or `oldestFirst`. */
    val newestFirst: Boolean get() = raw.string("sort") != OLDEST_FIRST

    /** At most this many photos (the newest or oldest); null for all. */
    val limit: Int? get() = (raw["limit"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }

    /** When it was last changed, in seconds since 1970. */
    val modifiedAt: Double get() = (raw["modifiedAt"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
    val deleted: Boolean get() = (raw["deleted"] as? JsonPrimitive)?.booleanOrNull ?: false

    /** This record with [changes] applied and [modifiedAt] stamped; other fields stay. */
    fun with(modifiedAt: Double, changes: Map<String, JsonElement?>): SmartAlbum {
        val fields = raw.toMutableMap()
        changes.forEach { (key, value) ->
            if (value == null ||
                value == JsonNull
            ) {
                fields.remove(key)
            } else {
                fields[key] = value
            }
        }
        fields["modifiedAt"] = JsonPrimitive(modifiedAt)
        return SmartAlbum(JsonObject(fields))
    }

    fun renamed(name: String, modifiedAt: Double) = with(modifiedAt, mapOf("name" to JsonPrimitive(name)))

    /** A tombstone, so another device does not bring the album back. */
    fun deleted(modifiedAt: Double) = with(modifiedAt, mapOf("deleted" to JsonPrimitive(true)))

    override fun equals(other: Any?) = other is SmartAlbum && other.raw == raw

    override fun hashCode() = raw.hashCode()

    override fun toString() = "SmartAlbum($raw)"

    companion object {
        private const val OLDEST_FIRST = "oldestFirst"

        fun create(name: String, rule: SmartRule, modifiedAt: Double, id: String = UUID.randomUUID().toString()) =
            SmartAlbum(
                JsonObject(
                    mapOf(
                        "id" to JsonPrimitive(id.uppercase()),
                        "name" to JsonPrimitive(name),
                        "rule" to rule.toJson(),
                        "sort" to JsonPrimitive("newestFirst"),
                        "modifiedAt" to JsonPrimitive(modifiedAt),
                    ),
                ),
            )

        /** A record as read; null without an id. */
        fun fromJson(json: JsonElement): SmartAlbum? =
            (json as? JsonObject)?.takeIf { !it.string("id").isNullOrEmpty() }?.let(::SmartAlbum)

        private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}

/**
 * The smart albums file (iOS `SyncedList`): `{"version":1,"items":[…]}`, merged record by record. The newer
 * `modifiedAt` wins; on a tie a deletion, else the record whose JSON sorts first, so every device ends with the same
 * list. Tombstones older than [TOMBSTONE_LIFETIME_S] are dropped. Unknown top-level fields are kept.
 */
data class SmartAlbumList(
    val albums: List<SmartAlbum> = emptyList(),
    val version: Int = VERSION,
    val extra: JsonObject = JsonObject(emptyMap()),
) {
    /** The albums that are not deleted. */
    val live: List<SmartAlbum> get() = albums.filterNot { it.deleted }

    fun merged(other: SmartAlbumList, nowSeconds: Double): SmartAlbumList {
        val byId = LinkedHashMap<String, SmartAlbum>()
        for (album in albums + other.albums) {
            byId[album.id] = byId[album.id]?.let { winner(it, album) } ?: album
        }
        val cutoff = nowSeconds - TOMBSTONE_LIFETIME_S
        val merged = byId.values.filterNot { it.deleted && it.modifiedAt < cutoff }
        return SmartAlbumList(merged, maxOf(version, other.version), JsonObject(other.extra + extra))
    }

    /** Adds or replaces [album]. */
    fun upsert(album: SmartAlbum): SmartAlbumList {
        val index = albums.indexOfFirst { it.id == album.id }
        return copy(albums = if (index < 0) albums + album else albums.toMutableList().also { it[index] = album })
    }

    /** A stamp newer than the record's last change, even when this device's clock is behind (iOS `stamp(after:)`). */
    fun stamp(id: String?, nowSeconds: Double): Double {
        val previous = albums.firstOrNull { it.id == id }?.modifiedAt ?: return nowSeconds
        return if (previous >= nowSeconds) previous + STAMP_STEP_S else nowSeconds
    }

    fun encode(): String {
        val fields = extra.toMutableMap()
        fields["version"] = JsonPrimitive(version)
        fields["items"] = JsonArray(albums.map { it.raw })
        return pretty.encodeToString(JsonElement.serializer(), sorted(JsonObject(fields)))
    }

    companion object {
        const val PATH = "/.nextcloud-photos/smart-albums.json"
        const val VERSION = 1
        const val TOMBSTONE_LIFETIME_S = 90.0 * 86_400
        private const val STAMP_STEP_S = 0.001
        private val json = Json { ignoreUnknownKeys = true }
        private val pretty = Json { prettyPrint = true }

        /** The file's lists; null for a file that is not such a list (it is left alone then). */
        fun decode(text: String): SmartAlbumList? {
            val root = try {
                json.parseToJsonElement(text)
            } catch (_: SerializationException) {
                return null
            } as? JsonObject ?: return null
            val items =
                root["items"] as? JsonArray ?: if (root.containsKey("items")) return null else JsonArray(emptyList())
            val version = (root["version"] as? JsonPrimitive)?.intOrNull ?: VERSION
            return SmartAlbumList(
                albums = items.mapNotNull(SmartAlbum::fromJson),
                version = version,
                extra = JsonObject(root - "items" - "version"),
            )
        }

        private fun winner(a: SmartAlbum, b: SmartAlbum): SmartAlbum = when {
            a.modifiedAt != b.modifiedAt -> if (a.modifiedAt > b.modifiedAt) a else b
            a.deleted != b.deleted -> if (a.deleted) a else b
            else -> if (canonical(a.raw) <= canonical(b.raw)) a else b
        }

        private fun canonical(value: JsonElement) = json.encodeToString(JsonElement.serializer(), sorted(value))

        /** Keys in order at every level, as iOS writes the file (`.sortedKeys`). */
        private fun sorted(value: JsonElement): JsonElement = when (value) {
            is JsonObject -> JsonObject(value.entries.sortedBy { it.key }.associate { it.key to sorted(it.value) })
            is JsonArray -> JsonArray(value.map(::sorted))
            else -> value
        }
    }
}
