/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.domain.search.ContentLabels.Label
import org.junit.Assert.assertEquals
import org.junit.Test

class ContentLabelsTest {
    @Test
    fun confidentLabelsAsWordsMostConfidentFirst() {
        val words = ContentLabels.words(
            listOf(
                Label("Dog", 0.8f),
                Label("Sports_car", 0.95f),
                Label("Cat", 0.3f),
                Label("dog", 0.75f),
                Label(" ", 0.9f),
            ),
        )
        assertEquals(listOf("sports car", "dog"), words)
    }

    @Test
    fun atMostTenLabels() {
        val labels = (1..15).map { Label("label$it", 0.7f + it / 100f) }
        val words = ContentLabels.words(labels)
        assertEquals(ContentLabels.MAXIMUM_LABELS, words.size)
        assertEquals("label15", words.first())
    }

    @Test
    fun textLinesCleanedAndJoined() {
        assertEquals(
            "CAFÉ DE PARIS\nOpen daily 9 – 18",
            ContentLabels.text(listOf("  CAFÉ DE  PARIS ", "", "Open\tdaily 9 – 18")),
        )
        assertEquals("", ContentLabels.text(emptyList()))
    }

    @Test
    fun longTextEndsAtALine() {
        val line = "x".repeat(900)
        val text = ContentLabels.text(listOf(line, line, line))
        assertEquals("$line\n$line", text)
        // One line longer than the limit is cut.
        assertEquals(ContentLabels.MAXIMUM_TEXT, ContentLabels.text(listOf("y".repeat(5000))).length)
    }
}
