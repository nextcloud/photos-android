/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.extras

import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min

/** How the front of a postcard frames the photo (as iOS `PostcardStyle`, with its raw values). */
enum class PostcardStyle(val raw: String) {
    /** A white border, as a print from the corner shop. */
    CLASSIC("classic"),

    /** The photo to the edges, with room for the "Greetings from" lettering. */
    EDGE_TO_EDGE("edgeToEdge"),

    /** Red and blue airmail stripes around a white border. */
    AIRMAIL("airmail"),

    /** A cream border with scalloped edges and warm, faded colours. */
    VINTAGE("vintage"),
}

/** What a postcard says (as iOS `PostcardContent`); the photo goes to the renderer on its own. */
data class PostcardContent(
    val style: PostcardStyle = PostcardStyle.CLASSIC,
    /** The handwritten message on the back. */
    val message: String = "",
    /** "To" on the address side: a name, not an address (the card is sent as a link). */
    val recipient: String = "",
    /** "Greetings from …" lettering on the front; empty for none. */
    val greeting: String = "",
    /** The postmark: where and when the photo was taken (the place may be empty). */
    val place: String = "",
    val date: LocalDate,
) {
    companion object {
        /** The longest message that still reads well in the handwriting at the smallest size. */
        const val MAXIMUM_MESSAGE_LENGTH = 400
        private const val MAXIMUM_LINES = 12

        /** The message as it is printed: trimmed, at most [MAXIMUM_MESSAGE_LENGTH] characters and 12 lines. */
        fun printedMessage(message: String): String {
            val text = message.trim().lines().take(MAXIMUM_LINES).joinToString("\n")
            if (text.length <= MAXIMUM_MESSAGE_LENGTH) return text
            // Cut at the last space before the limit, so no word is cut in half.
            val head = text.take(MAXIMUM_MESSAGE_LENGTH - 1)
            val space = head.indexOfLast { it.isWhitespace() }
            val cut = if (space >= 0) head.substring(0, space) else head
            return cut.trim() + "…"
        }
    }
}

/** A rectangle of a postcard, in pixels with the origin at the top left. */
data class CardRect(val x: Double, val y: Double, val width: Double, val height: Double) {
    val maxX: Double get() = x + width
    val maxY: Double get() = y + height

    fun inset(by: Double) = CardRect(x + by, y + by, width - 2 * by, height - 2 * by)
}

/** A point of a postcard, in pixels. */
data class CardPoint(val x: Double, val y: Double)

/**
 * Where everything goes on a postcard (ported from photos-apple `PostcardLayout`): pure geometry, both sides the same
 * size, so the card can be turned over in place.
 */
@Suppress("MagicNumber") // iOS's proportions
class PostcardLayout(val width: Double, val height: Double) {
    val isPortrait: Boolean get() = height > width
    private val short: Double get() = min(width, height)
    private val bounds: CardRect get() = CardRect(0.0, 0.0, width, height)

    /** The border around the photo. */
    fun borderWidth(style: PostcardStyle): Double = when (style) {
        PostcardStyle.CLASSIC -> short * 0.045
        PostcardStyle.EDGE_TO_EDGE -> 0.0
        PostcardStyle.AIRMAIL -> short * 0.07
        PostcardStyle.VINTAGE -> short * 0.06
    }

    /** The rectangle the photo fills (aspect fill, cropped to it). */
    fun photoRect(style: PostcardStyle): CardRect = bounds.inset(borderWidth(style))

    /** The airmail stripes: the band between the card's edge and the inner white margin. */
    val airmailStripeWidth: Double get() = short * 0.035

    /** The "Greetings from" lettering: the lower part of the photo, with a margin. */
    fun greetingRect(style: PostcardStyle): CardRect {
        val photo = photoRect(style)
        val margin = short * 0.05
        val band = photo.height * 0.26
        return CardRect(photo.x + margin, photo.maxY - margin - band, photo.width - 2 * margin, band)
    }

    /** The radius of the scallops of the vintage edge. */
    val scallopRadius: Double get() = short * 0.012

    /** The paper margin of the back. */
    val backMargin: Double get() = short * 0.06

    /** The stamp, in the top right corner. */
    val stampRect: CardRect
        get() {
            val stampWidth = short * 0.17
            return CardRect(width - backMargin - stampWidth, backMargin, stampWidth, stampWidth * 1.2)
        }

    val postmarkRadius: Double get() = short * 0.095

    /** The postmark: a circle overlapping the stamp's lower left corner a little, so its words stay readable. */
    val postmarkCenter: CardPoint
        get() = CardPoint(stampRect.x - postmarkRadius * 0.4, stampRect.maxY - short * 0.025)

    /** The "POSTCARD" heading at the top. */
    val headingRect: CardRect
        get() {
            val band = short * 0.05
            return if (isPortrait) {
                CardRect(backMargin, backMargin, stampRect.x - postmarkRadius * 1.3 - backMargin, band)
            } else {
                CardRect(backMargin, backMargin, width / 2 - backMargin, band)
            }
        }

    /** The line between message and address (vertical in landscape, horizontal in portrait). */
    val divider: Pair<CardPoint, CardPoint>
        get() = if (isPortrait) {
            val y = height * 0.66
            CardPoint(backMargin, y) to CardPoint(width - backMargin, y)
        } else {
            val x = width * 0.56
            CardPoint(x, stampRect.maxY * 0.6) to CardPoint(x, height - backMargin)
        }

    /** Where the message is written. */
    val messageRect: CardRect
        get() {
            val top = headingRect.maxY + short * 0.04
            if (isPortrait) {
                val bottom = divider.first.y - short * 0.04
                val below = max(stampRect.maxY, postmarkCenter.y + postmarkRadius) + short * 0.04
                val y = max(top, below)
                return CardRect(backMargin, y, width - 2 * backMargin, max(0.0, bottom - y))
            }
            val right = divider.first.x - short * 0.05
            return CardRect(backMargin, top, right - backMargin, height - backMargin - top)
        }

    /** The address lines, top to bottom; the first one carries "To:" and the name. */
    val addressLines: List<Pair<CardPoint, CardPoint>>
        get() {
            val count = 3
            val right = width - backMargin
            val bottom = height - backMargin - short * 0.04
            val left: Double
            val top: Double
            if (isPortrait) {
                left = backMargin
                top = divider.first.y + short * 0.12
            } else {
                left = divider.first.x + short * 0.05
                top = max(stampRect.maxY, postmarkCenter.y + postmarkRadius) + short * 0.12
            }
            val step = (bottom - top) / (count - 1)
            return (0 until count).map { CardPoint(left, top + it * step) to CardPoint(right, top + it * step) }
        }

    /** The message's font size: as large as fits, between these. */
    val messageFontRange: ClosedFloatingPointRange<Double> get() = (short * 0.038)..(short * 0.068)

    companion object {
        private const val LONG_SIDE = 1800.0
        private const val SHORT_SIDE = 1200.0
        private const val UPRIGHT = 0.95

        /** 6 × 4 inches at 300 dpi, upright for upright photos. */
        fun forPhoto(aspectRatio: Double): PostcardLayout =
            if (aspectRatio < UPRIGHT) PostcardLayout(SHORT_SIDE, LONG_SIDE) else PostcardLayout(LONG_SIDE, SHORT_SIDE)
    }
}

/** What a sent postcard leaves in the user's files (as iOS `PostcardFiles`): `/Postcards/<day> <place>/`. */
object PostcardFiles {
    const val ROOT_FOLDER = "/Postcards"
    const val FRONT_FILE = "1 Front.jpg"
    const val BACK_FILE = "2 Back.jpg"
    private const val MAX_NAME = 60
    private val FORBIDDEN = "/\\:*?\"<>|".toSet()

    /** "2026-11-25 Lisbon", or "2026-11-25 [fallback]" without a place; [attempt] > 1 adds a number. */
    fun folderName(date: LocalDate, place: String, fallback: String, attempt: Int = 1): String {
        val name = sanitized(place).ifEmpty { fallback }
        val base = "$date $name"
        return if (attempt > 1) "$base $attempt" else base
    }

    /** A place as part of a file name: no slashes, colons or control characters, at most 60 characters. */
    fun sanitized(text: String): String {
        val cleaned = text.map { if (it in FORBIDDEN || it.isISOControl() || it == '\n') ' ' else it }.joinToString("")
        val collapsed = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        return collapsed.trim('.', ' ').take(MAX_NAME).trim()
    }
}
