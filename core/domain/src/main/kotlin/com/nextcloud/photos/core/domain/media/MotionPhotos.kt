/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.media

import com.nextcloud.photos.core.model.MotionVideo

/**
 * Finds the video of an Android motion photo (SPEC §5.4): a JPEG whose XMP describes an MP4 appended to the image.
 * Two formats are understood:
 * - Motion Photo 1.0 (Pixel since 2021, Samsung since One UI 3): `GCamera:MotionPhoto="1"` and a `Container:Directory`
 *   whose items lie one after the other from the end of the file, with `Item:Length` and `Item:Padding`;
 * - the older MicroVideo (Pixel 2–5 `MVIMG_` files): `GCamera:MicroVideoOffset`, the video's distance from the end.
 *
 * Only the JPEG segments up to the image data are read, plus 8 bytes where the video should start to check that an MP4
 * (`ftyp`) is really there.
 */
object MotionPhotos {
    /** The embedded video, or null for a photo without one (or a JPEG edited since, whose XMP no longer fits). */
    suspend fun find(source: ByteSource): MotionVideo? {
        val xmp = xmp(source) ?: return null
        val video = parse(xmp, source.size) ?: return null
        val start = source.read(video.offset, MP4_CHECK)
        val isMp4 = start.size == MP4_CHECK &&
            String(start, Int.SIZE_BYTES, Int.SIZE_BYTES, Charsets.ISO_8859_1) == FTYP
        return video.takeIf { isMp4 }
    }

    /** The XMP packet of a JPEG: the APP1 segment with Adobe's XMP name space, before the image data starts. */
    internal suspend fun xmp(source: ByteSource): String? {
        val soi = source.read(0, 2)
        if (soi.size < 2 || soi.unsigned(0, 2) != SOI) return null
        var position = 2L
        repeat(MAX_SEGMENTS) {
            val segment = segment(source, position) ?: return null
            if (segment.marker == APP1) xmpPacket(source, segment)?.let { return it }
            position = segment.end
        }
        return null
    }

    /** A JPEG marker at [position] and the bytes it takes; null at the image data, the end or something broken. */
    private class Segment(val marker: Int, val position: Long, val size: Long) {
        val end get() = position + size
    }

    private suspend fun segment(source: ByteSource, position: Long): Segment? {
        val header = source.read(position, SEGMENT_HEADER)
        val marker = header.takeIf { it.size >= 2 && it.unsigned(0, 1) == MARKER_START }?.unsigned(1, 1)?.toInt()
        return when {
            marker == null || marker == SOS || marker == EOI -> null
            marker == FILL -> Segment(marker, position, 1)
            marker in STANDALONE -> Segment(marker, position, 2)
            header.size < SEGMENT_HEADER -> null
            else -> header.unsigned(2, 2).takeIf { it >= 2 }?.let { Segment(marker, position, 2 + it) }
        }
    }

    private suspend fun xmpPacket(source: ByteSource, segment: Segment): String? {
        val length = (segment.size - SEGMENT_HEADER).toInt()
        if (length <= XMP_NAMESPACE.size) return null
        val body = source.read(segment.position + SEGMENT_HEADER, length)
        return if (body.startsWith(XMP_NAMESPACE)) {
            String(body, XMP_NAMESPACE.size, body.size - XMP_NAMESPACE.size, Charsets.UTF_8)
        } else {
            null
        }
    }

    /** Where the video lies in a file of [fileSize] bytes, as the XMP says; not checked against the file. */
    fun parse(xmp: String, fileSize: Long): MotionVideo? {
        if (value(xmp, "MotionPhoto") == "0") return null
        val video = containerVideo(xmp, fileSize) ?: microVideo(xmp, fileSize) ?: return null
        return video.takeIf { it.offset > 0 && it.length > 0 && it.offset + it.length <= fileSize }
    }

    /** Motion Photo 1.0: the items follow the primary image; each ends [Item.padding] bytes before the next starts. */
    private fun containerVideo(xmp: String, fileSize: Long): MotionVideo? {
        val directory = Regex("<(\\w+:)?Directory\\b.*?</(\\w+:)?Directory>", RegexOption.DOT_MATCHES_ALL).find(xmp)
            ?: return null
        val items = Regex("<(\\w+:)?Item\\b.*?(/>|</(\\w+:)?Item>)", RegexOption.DOT_MATCHES_ALL)
            .findAll(directory.value)
            .map { match ->
                val text = match.value
                Item(value(text, "Mime"), value(text, "Semantic"), value(text, "Length"), value(text, "Padding"))
            }
            .toList()
        var end = fileSize
        for (item in items.drop(1).asReversed()) {
            end -= item.padding?.toLongOrNull() ?: 0
            val length = item.length?.toLongOrNull() ?: return null
            val start = end - length
            if (item.semantic == MOTION_SEMANTIC || item.mime?.startsWith(VIDEO_MIME) == true) {
                return MotionVideo(start, length)
            }
            end = start
        }
        return null
    }

    private fun microVideo(xmp: String, fileSize: Long): MotionVideo? {
        if (value(xmp, "MicroVideo") == "0") return null
        val offset = value(xmp, "MicroVideoOffset")?.toLongOrNull() ?: return null
        return MotionVideo(fileSize - offset, offset)
    }

    private class Item(val mime: String?, val semantic: String?, val length: String?, val padding: String?)

    /** An XMP property in attribute (`GCamera:X="1"`) or element form (`<GCamera:X>1</GCamera:X>`), any prefix. */
    private fun value(xmp: String, name: String): String? {
        val attribute = Regex("\\b\\w+:$name\\s*=\\s*[\"']([^\"']*)[\"']").find(xmp)
        val element = Regex("<\\w+:$name>\\s*([^<]*?)\\s*</\\w+:$name>").find(xmp)
        return (attribute ?: element)?.groupValues?.get(1)?.trim()
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

    private const val SOI = 0xFFD8L
    private const val MARKER_START = 0xFFL
    private const val FILL = 0xFF
    private const val SOS = 0xDA
    private const val EOI = 0xD9
    private const val APP1 = 0xE1
    private val STANDALONE = setOf(0x01) + (0xD0..0xD7)
    private const val SEGMENT_HEADER = 4
    private const val MAX_SEGMENTS = 64
    private const val MP4_CHECK = 8
    private const val FTYP = "ftyp"
    private const val MOTION_SEMANTIC = "MotionPhoto"
    private const val VIDEO_MIME = "video/"
    private val XMP_NAMESPACE = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1)
}
