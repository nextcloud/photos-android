/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.push

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * What the notifications app pushes (its `docs/push-v2.md` "encrypted subject data", the same JSON for web push in
 * `docs/webpush-v2.md`), once decrypted.
 */
sealed interface PushMessage {
    /** A new notification: [nid] to fetch it, the app it is from, its subject (shortened) and what it is about. */
    data class Notification(
        val nid: Int,
        val app: String,
        val subject: String,
        val objectType: String,
        val objectId: String,
    ) : PushMessage

    /** Notifications that were read or removed elsewhere (`delete`, `delete-multiple`). */
    data class Delete(val nids: List<Int>) : PushMessage

    /** All notifications of the account were removed (`delete-all`). */
    data object DeleteAll : PushMessage

    /** Web push only: the token that activates a new subscription (`activationToken`). */
    data class Activation(val token: String) : PushMessage
}

object PushMessages {
    private val json = Json { ignoreUnknownKeys = true }

    /** The message in [text], or null when it is none of the known shapes. */
    fun parse(text: String): PushMessage? {
        val data = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val token = data.string("activationToken")
        val nid = (data["nid"] as? JsonPrimitive)?.intOrNull
        return when {
            token != null -> PushMessage.Activation(token)

            data.flag("delete-all") -> PushMessage.DeleteAll

            data.flag("delete-multiple") -> PushMessage.Delete(
                (data["nids"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }.orEmpty(),
            )

            nid == null -> null

            data.flag("delete") -> PushMessage.Delete(listOf(nid))

            else -> PushMessage.Notification(
                nid = nid,
                app = data.string("app").orEmpty(),
                subject = data.string("subject").orEmpty(),
                objectType = data.string("type").orEmpty(),
                objectId = data.string("id").orEmpty(),
            )
        }
    }

    private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.flag(key: String): Boolean = (get(key) as? JsonPrimitive)?.booleanOrNull == true
}
