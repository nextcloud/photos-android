/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.extras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Postcards (SPEC §8, as photos-apple `PostcardTests` in FamilyTests). */
class PostcardTest {
    private fun CardRect.contains(other: CardRect) =
        other.x >= x - 0.5 && other.y >= y - 0.5 && other.maxX <= maxX + 0.5 && other.maxY <= maxY + 0.5

    private fun CardRect.intersects(other: CardRect) =
        x < other.maxX && other.x < maxX && y < other.maxY && other.y < maxY

    @Test
    fun cardsAreSixByFourAndUprightForUprightPhotos() {
        assertEquals(1800.0 to 1200.0, PostcardLayout.forPhoto(1.5).let { it.width to it.height })
        assertEquals(1200.0 to 1800.0, PostcardLayout.forPhoto(0.75).let { it.width to it.height })
        assertFalse("square photos get a landscape card", PostcardLayout.forPhoto(1.0).isPortrait)
    }

    @Test
    fun everythingOnTheBackStaysOnTheCard() {
        for (layout in listOf(PostcardLayout.forPhoto(1.5), PostcardLayout.forPhoto(0.6))) {
            val card = CardRect(0.0, 0.0, layout.width, layout.height)
            assertTrue(card.contains(layout.stampRect))
            assertTrue(card.contains(layout.messageRect))
            assertTrue(card.contains(layout.headingRect))
            assertTrue("room for a few lines", layout.messageRect.height > layout.height * 0.25)
            assertFalse("the message never runs under the stamp", layout.messageRect.intersects(layout.stampRect))
            val r = layout.postmarkRadius
            val postmark = CardRect(layout.postmarkCenter.x - r, layout.postmarkCenter.y - r, 2 * r, 2 * r)
            assertTrue(card.contains(postmark))
            layout.addressLines.forEach { (from, to) ->
                assertTrue(from.x >= 0 && to.x <= layout.width && from.y <= layout.height)
            }
        }
    }

    @Test
    fun theFrontsBorderDependsOnTheStyle() {
        val layout = PostcardLayout.forPhoto(1.5)
        assertEquals(CardRect(0.0, 0.0, layout.width, layout.height), layout.photoRect(PostcardStyle.EDGE_TO_EDGE))
        for (style in listOf(PostcardStyle.CLASSIC, PostcardStyle.AIRMAIL, PostcardStyle.VINTAGE)) {
            val rect = layout.photoRect(style)
            assertTrue(rect.x > 0 && rect.y > 0 && rect.maxX < layout.width && rect.maxY < layout.height)
        }
        assertTrue(
            "a white margin inside the stripes",
            layout.borderWidth(PostcardStyle.AIRMAIL) > layout.airmailStripeWidth,
        )
    }

    @Test
    fun messageIsTrimmedAndLimited() {
        assertEquals("Hello!", PostcardContent.printedMessage("  Hello!\n "))
        assertEquals(
            PostcardContent.MAXIMUM_MESSAGE_LENGTH,
            PostcardContent.printedMessage("a".repeat(900)).length,
        )
        val words = PostcardContent.printedMessage("word ".repeat(200))
        assertTrue("cut between words", words.endsWith("word…"))
        assertTrue(words.length <= PostcardContent.MAXIMUM_MESSAGE_LENGTH)
        val lines = (1..20).joinToString("\n")
        assertEquals(12, PostcardContent.printedMessage(lines).lines().size)
    }

    @Test
    fun folderNamesAreSafeAndDated() {
        val date = LocalDate.of(2026, 11, 25)
        assertEquals("2026-11-25 Lisbon", PostcardFiles.folderName(date, "Lisbon", "Postcard"))
        assertEquals("2026-11-25 Lisbon 3", PostcardFiles.folderName(date, "Lisbon", "Postcard", attempt = 3))
        assertEquals("2026-11-25 a b c d", PostcardFiles.folderName(date, "a/b:c\nd", "Postcard"))
        assertEquals("2026-11-25 Postcard", PostcardFiles.folderName(date, "..", "Postcard"))
        assertEquals(60, PostcardFiles.sanitized("x".repeat(100)).length)
    }
}
