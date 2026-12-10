/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wear

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.nextcloud.photos.core.model.WatchDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.InputStream

/**
 * What the phone sent last (SPEC §10): the digest and its JPEGs in the app's own folder. Only file names the digest
 * allows are written ([WatchDigest.isValidFileName]); photos no longer in the digest are deleted.
 */
class DigestStore(context: Context) {
    private val folder = File(context.filesDir, FOLDER)
    private val digestFile = File(folder, DIGEST_FILE)
    private val state = MutableStateFlow(readDigest())

    /** The digest, null before the phone sent one. */
    val digest: StateFlow<WatchDigest?> = state.asStateFlow()

    /** The photo's JPEG when it is here. */
    fun file(name: String): File? = File(folder, name).takeIf { WatchDigest.isValidFileName(name) && it.isFile }

    fun has(name: String): Boolean = file(name) != null

    /** Decodes a photo to at most [maxEdge] pixels on its longest side. */
    fun bitmap(name: String, maxEdge: Int): Bitmap? {
        val file = file(name) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /**
     * Keeps [digest]: the photos it names are read with [open] when they are not here yet (null when the phone did not
     * send one), the others are deleted. A digest is kept only once its photos are, so the app never shows a hole.
     */
    @Synchronized
    fun save(digest: WatchDigest, open: (String) -> InputStream?) {
        folder.mkdirs()
        val names = digest.files.filter(WatchDigest::isValidFileName).toSet()
        val arrived = names.filter { has(it) || copy(it, open) }.toSet()
        // Photos that did not arrive are left out of what is shown, and the rest is kept consistent with it.
        val kept = digest.copy(photos = digest.photos.filter { it.file in arrived })
        val keptDigest = if (kept.photoOfTheDayEntry == null) kept.copy(photoOfTheDay = null) else kept
        val partialDigest = File(folder, "$DIGEST_FILE$PARTIAL")
        partialDigest.writeText(keptDigest.encode())
        partialDigest.renameTo(digestFile)
        folder.listFiles()?.forEach { file ->
            if (file.name != DIGEST_FILE && file.name !in keptDigest.files) file.delete()
        }
        state.value = keptDigest
    }

    /** Writes the photo [name] from [open]; false when the phone did not send it. */
    private fun copy(name: String, open: (String) -> InputStream?): Boolean {
        val stream = open(name) ?: return false
        val partial = File(folder, "$name$PARTIAL")
        stream.use { input -> partial.outputStream().use { input.copyTo(it) } }
        return partial.renameTo(File(folder, name)).also { if (!it) partial.delete() }
    }

    /** The phone app's data item is gone (the app was removed there): nothing is shown any more. */
    @Synchronized
    fun clear() {
        folder.deleteRecursively()
        state.value = null
    }

    /** Reads the file again (another process, such as the tile's, may have written it). */
    fun reload() {
        state.value = readDigest()
    }

    private fun readDigest(): WatchDigest? =
        digestFile.takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }?.let(WatchDigest::decode)

    companion object {
        private const val FOLDER = "watch-digest"
        private const val DIGEST_FILE = "digest.json"
        private const val PARTIAL = ".part"

        @Volatile
        private var instance: DigestStore? = null

        /** The app's one store. */
        fun get(context: Context): DigestStore = instance ?: synchronized(this) {
            instance ?: DigestStore(context.applicationContext).also { instance = it }
        }
    }
}
