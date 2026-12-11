/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.faces

import com.nextcloud.photos.core.model.FaceBox
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.util.UUID
import kotlin.math.roundToLong

/**
 * The names and assignments of the people found on the user's devices (SPEC §7.9, ported from photos-apple
 * `DevicePeopleDocument`, iOS §22.3), as they are shared between the devices: `.nextcloud-photos/people.json`.
 *
 * Each device finds faces and groups them by itself; what it shares is what only the user can say: who someone is (a
 * name), which faces are theirs (faces the user assigned, and some of the faces they had when named, so another device
 * can find the same person among its own groups) and which are not. A face is its photo's file id and its box, which
 * every device finds again in about the same place on the same preview. Fields this app does not know (a newer
 * version's) are kept when it writes the file again (SPEC §11).
 */
data class DevicePeopleDocument(
    val version: Int = CURRENT_VERSION,
    /** People by a random id that stays theirs on every device. */
    val people: Map<String, Person> = emptyMap(),
    /** Top-level fields of a newer version, written back as they were. */
    val unknown: Map<String, JsonElement> = emptyMap(),
) {
    /** A face, with when the user said something about it (seconds since 1970). */
    data class FaceRef(val fileId: Long, val box: FaceBox, val at: Double) {
        /** The same face: the same photo and boxes that overlap by more than half. */
        fun isSameFace(fileId: Long, box: FaceBox): Boolean =
            this.fileId == fileId && FaceClustering.overlap(this.box, box) > FaceClustering.SAME_FACE_OVERLAP

        companion object {
            /** A face with its box rounded to 1/1000 (normalized, top-left origin), as iOS writes it. */
            fun of(fileId: Long, box: FaceBox, at: Double) = FaceRef(fileId, rounded(box), at)

            private fun rounded(box: FaceBox): FaceBox {
                fun round(value: Double) = (value * PRECISION).roundToLong() / PRECISION
                return FaceBox(round(box.x), round(box.y), round(box.width), round(box.height))
            }

            private const val PRECISION = 1000.0
        }
    }

    data class Person(
        val name: String? = null,
        /** When the name, [deleted] or [mergedInto] last changed (seconds since 1970): the newest wins. */
        val updatedAt: Double,
        /** Removed by the user: their faces are no one's. */
        val deleted: Boolean = false,
        /** Put together with this person (the id of the other one). */
        val mergedInto: String? = null,
        /** Faces that are this person. */
        val faces: List<FaceRef> = emptyList(),
        /** Faces that are not this person ("Not this person"). */
        val rejected: List<FaceRef> = emptyList(),
        /** Fields of a newer version, written back as they were. */
        val unknown: Map<String, JsonElement> = emptyMap(),
    ) {
        /** Whether the user said this face is the person (true), is not (false), or nothing (null): the newest wins. */
        fun says(fileId: Long, box: FaceBox): Boolean? {
            val yes = faces.filter { it.isSameFace(fileId, box) }.maxOfOrNull { it.at }
            val no = rejected.filter { it.isSameFace(fileId, box) }.maxOfOrNull { it.at }
            return when {
                yes == null && no == null -> null
                no == null -> true
                yes == null -> false
                else -> yes > no
            }
        }
    }

    /** The people that are still in use: not deleted, not merged into someone else. */
    val activePeople: Map<String, Person> get() = people.filterValues { !it.deleted && it.mergedInto == null }

    /** Where a person ended up after merges (itself when not merged; null when that person was deleted). */
    fun resolved(id: String): String? {
        var current = id
        val seen = HashSet<String>()
        while (seen.add(current)) current = people[current]?.mergedInto ?: break
        return current.takeUnless { people[it]?.deleted == true }
    }

    /**
     * This version and another one (another device's, read from the server) in one: per person the newer name,
     * deletion and merge win; faces and rejections of both are kept, a face said both ways keeps the newer word.
     */
    fun merged(other: DevicePeopleDocument): DevicePeopleDocument {
        val result = people.toMutableMap()
        other.people.forEach { (id, theirs) ->
            val ours = result[id]
            result[id] = if (ours == null) {
                theirs
            } else {
                (if (ours.updatedAt >= theirs.updatedAt) ours else theirs).copy(
                    faces = union(ours.faces, theirs.faces),
                    rejected = union(ours.rejected, theirs.rejected),
                )
            }
        }
        return DevicePeopleDocument(maxOf(version, other.version), result, other.unknown + unknown)
    }

    /** Names a person (a new id when [id] is null), with the faces that let other devices find them. */
    fun name(id: String?, name: String, anchors: List<FaceRef>, at: Double): Pair<DevicePeopleDocument, String> {
        val key = id ?: UUID.randomUUID().toString().uppercase()
        val person = (people[key] ?: Person(updatedAt = at)).let {
            it.copy(name = name, updatedAt = at, deleted = false, mergedInto = null, faces = union(it.faces, anchors))
        }
        return copy(people = people + (key to person)) to key
    }

    /** The user put [faces] to the person [id]; they leave everyone else. */
    fun assign(faces: List<FaceRef>, id: String, at: Double): DevicePeopleDocument {
        val stamped = faces.map { FaceRef.of(it.fileId, it.box, at) }
        val said = { ref: FaceRef -> stamped.any { it.isSameFace(ref.fileId, ref.box) } }
        val result = people.mapValues { (key, person) ->
            if (key == id) person else person.copy(faces = person.faces.filterNot(said))
        }.toMutableMap()
        val person = result[id] ?: Person(updatedAt = at)
        // Said again, newer: a face that was rejected before is theirs now.
        result[id] = person.copy(faces = union(stamped, person.faces), rejected = person.rejected.filterNot(said))
        return copy(people = result)
    }

    /** The user said [faces] are not the person [id]. */
    fun reject(faces: List<FaceRef>, id: String, at: Double): DevicePeopleDocument {
        val person = people[id] ?: return this
        val stamped = faces.map { FaceRef.of(it.fileId, it.box, at) }
        val updated = person.copy(
            rejected = union(stamped, person.rejected),
            faces = person.faces.filterNot { ref -> stamped.any { it.isSameFace(ref.fileId, ref.box) } },
        )
        return copy(people = people + (id to updated))
    }

    fun merge(id: String, target: String, at: Double): DevicePeopleDocument {
        if (id == target) return this
        val person = people[id] ?: return this
        val into = people[target] ?: return this
        val joined = into.copy(
            faces = union(into.faces, person.faces),
            rejected = union(into.rejected, person.rejected),
        )
        return copy(people = people + (target to joined) + (id to person.copy(mergedInto = target, updatedAt = at)))
    }

    fun delete(id: String, at: Double): DevicePeopleDocument {
        val person = people[id] ?: return this
        return copy(people = people + (id to person.copy(deleted = true, updatedAt = at)))
    }

    /** The file's JSON: the people with their fields in a stable order, unknown fields as they were read. */
    fun encode(): String {
        val root = LinkedHashMap<String, JsonElement>(unknown)
        root["version"] = JsonPrimitive(version)
        root["people"] = JsonObject(people.toSortedMap().mapValues { (_, person) -> person.toJson() })
        return json.encodeToString(JsonElement.serializer(), JsonObject(root))
    }

    companion object {
        const val FILE_NAME = "people.json"
        const val PATH = "/.nextcloud-photos/$FILE_NAME"
        const val CURRENT_VERSION = 1

        /** How many faces of a person are written when they are named (the clearest ones). */
        const val ANCHORS_PER_PERSON = 24

        private val json = Json { prettyPrint = false }
        private val PERSON_KEYS = setOf("name", "updatedAt", "deleted", "mergedInto", "faces", "rejected")
        private val ROOT_KEYS = setOf("version", "people")

        /** The document of a file; null when it is not one (another file, broken JSON). */
        fun decode(text: String): DevicePeopleDocument? {
            val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
            val people = (root["people"] as? JsonObject).orEmpty().mapNotNull { (id, value) ->
                (value as? JsonObject)?.let { id to readPerson(it) }
            }.toMap()
            return DevicePeopleDocument(
                version = (root["version"] as? JsonPrimitive)?.intOrNull ?: CURRENT_VERSION,
                people = people,
                unknown = root.filterKeys { it !in ROOT_KEYS },
            )
        }

        /** Both lists, one entry per face with its newest time. */
        internal fun union(a: List<FaceRef>, b: List<FaceRef>): List<FaceRef> {
            val result = mutableListOf<FaceRef>()
            (a + b).sortedWith(compareBy<FaceRef> { it.fileId }.thenByDescending { it.at }).forEach { ref ->
                if (result.none { it.isSameFace(ref.fileId, ref.box) }) result += ref
            }
            return result
        }

        private fun readPerson(json: JsonObject) = Person(
            name = (json["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content,
            updatedAt = (json["updatedAt"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            deleted = (json["deleted"] as? JsonPrimitive)?.booleanOrNull ?: false,
            mergedInto = (json["mergedInto"] as? JsonPrimitive)?.takeIf { it.isString }?.content,
            faces = readFaces(json["faces"]),
            rejected = readFaces(json["rejected"]),
            unknown = json.filterKeys { it !in PERSON_KEYS },
        )

        private fun readFaces(element: JsonElement?): List<FaceRef> = (element as? JsonArray).orEmpty().mapNotNull {
            val face = it as? JsonObject ?: return@mapNotNull null
            val fileId = (face["fileId"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
            val box = face["box"] as? JsonObject ?: return@mapNotNull null
            fun value(key: String) = (box[key] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            FaceRef(
                fileId,
                FaceBox(value("x"), value("y"), value("width"), value("height")),
                (face["at"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            )
        }

        private fun Person.toJson(): JsonObject {
            val fields = LinkedHashMap<String, JsonElement>(unknown)
            name?.let { fields["name"] = JsonPrimitive(it) }
            fields["updatedAt"] = JsonPrimitive(updatedAt)
            fields["deleted"] = JsonPrimitive(deleted)
            mergedInto?.let { fields["mergedInto"] = JsonPrimitive(it) }
            fields["faces"] = JsonArray(faces.map { it.toJson() })
            fields["rejected"] = JsonArray(rejected.map { it.toJson() })
            return JsonObject(fields)
        }

        private fun FaceRef.toJson() = JsonObject(
            mapOf(
                "fileId" to JsonPrimitive(fileId),
                "box" to JsonObject(
                    mapOf(
                        "x" to JsonPrimitive(box.x),
                        "y" to JsonPrimitive(box.y),
                        "width" to JsonPrimitive(box.width),
                        "height" to JsonPrimitive(box.height),
                    ),
                ),
                "at" to JsonPrimitive(at),
            ),
        )
    }
}
