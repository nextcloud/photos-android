/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.features

import com.nextcloud.photos.core.model.PhotosConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlin.io.encoding.Base64

/**
 * Reads the Photos settings from the web app's page (`initial-state-photos-<key>` inputs with base64 JSON), the
 * fallback when the server has no config API (as iOS §5.3, photos-server-api.md §2.1). Expect it to break one day:
 * anything unreadable falls back to the defaults.
 */
object InitialStateParser {
    private val inputRegex = Regex("""<input[^>]*id="initial-state-photos-([^"]+)"[^>]*value="([^"]*)"""")
    private val json = Json { ignoreUnknownKeys = true }

    /** All photos initial-state values of the page, decoded; values that are JSON in a JSON string are unwrapped. */
    fun parse(html: String): Map<String, JsonElement> = inputRegex.findAll(html).mapNotNull { match ->
        val (key, value) = match.destructured
        val decoded = runCatching { Base64.decode(value).decodeToString() }.getOrNull() ?: return@mapNotNull null
        val element = runCatching { json.parseToJsonElement(decoded) }.getOrNull() ?: return@mapNotNull null
        key to element.unwrapJsonString()
    }.toMap()

    fun toConfig(state: Map<String, JsonElement>): PhotosConfig {
        val defaults = PhotosConfig()
        return PhotosConfig(
            sourceFolders = state["photosSourceFolders"].strings()?.takeIf {
                it.isNotEmpty()
            } ?: defaults.sourceFolders,
            uploadFolder = state["photosLocation"].string() ?: defaults.uploadFolder,
            imageMimes = state["image-mimes"].strings()?.takeIf { it.isNotEmpty() } ?: defaults.imageMimes,
            videoMimes = state["video-mimes"].strings()?.takeIf { it.isNotEmpty() } ?: defaults.videoMimes,
            nomediaPaths = state["nomedia-paths"].strings() ?: defaults.nomediaPaths,
            croppedLayout = state["croppedLayout"].boolean() ?: defaults.croppedLayout,
            recognizeEnabled = state["recognize"].boolean() ?: defaults.recognizeEnabled,
            mapsEnabled = state["maps"].boolean() ?: defaults.mapsEnabled,
            systemTagsEnabled = state["systemtags"].boolean() ?: defaults.systemTagsEnabled,
            albumsSortOrder = state["albumsSortOrder"].string(),
            albumPhotosSortOrder = state["albumPhotosSortOrder"].string(),
            onThisDayNotifications = state["onThisDayNotifications"].boolean(),
        )
    }

    private fun JsonElement.unwrapJsonString(): JsonElement {
        val content = (this as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return this
        val trimmed = content.trim()
        if (!(trimmed.startsWith("[") || trimmed.startsWith("{"))) return this
        return runCatching { json.parseToJsonElement(trimmed) }.getOrDefault(this)
    }

    private fun JsonElement?.string(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonElement?.strings(): List<String>? = (this as? JsonArray)?.mapNotNull { it.string() }

    private fun JsonElement?.boolean(): Boolean? = (this as? JsonPrimitive)?.let {
        it.booleanOrNull ?: it.contentOrNull?.let { value -> value == "1" || value.equals("true", ignoreCase = true) }
    }
}
