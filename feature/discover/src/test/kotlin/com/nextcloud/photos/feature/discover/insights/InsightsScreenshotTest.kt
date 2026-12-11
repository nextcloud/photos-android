/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.insights

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.insights.InsightsState
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.insights.ExifFacts
import com.nextcloud.photos.core.domain.insights.InsightsRow
import com.nextcloud.photos.core.domain.insights.InsightsSummary
import com.nextcloud.photos.core.domain.insights.PhotoInsights
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.CullingMark
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Insights (SPEC §7.8): the cards, while reading, without camera data, and the keeper explanation. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h1800dp-xxhdpi")
class InsightsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    /** A small library: a Nikon with two lenses and a phone, some picked. */
    private val rows = List(40) { index ->
        val phone = index % 3 == 0
        InsightsRow(
            facts = if (phone) {
                ExifFacts(
                    camera = "iPhone 15 Pro",
                    focalLength = 6.8,
                    focalLength35 = 24.0,
                    aperture = 1.8,
                    iso = 50 + index * 10,
                    exposure = 1.0 / (120 + index * 20),
                    hour = 8 + index % 12,
                )
            } else {
                val wide = index % 2 == 0
                ExifFacts(
                    camera = "Nikon Z 6",
                    lens = if (wide) "NIKKOR Z 24-70mm f/4 S" else "NIKKOR Z 85mm f/1.8 S",
                    focalLength = if (wide) 24.0 + index else 85.0,
                    aperture = if (wide) 4.0 else 1.8,
                    iso = 100 * (1 + index % 8),
                    exposure = 1.0 / (60 * (1 + index % 5)),
                    hour = 6 + index % 15,
                )
            },
            mark = when {
                index % 4 == 0 -> CullingMark(flag = CullingFlag.PICK)
                index % 5 == 0 -> CullingMark(flag = CullingFlag.REJECT)
                else -> CullingMark.NONE
            },
        )
    }

    private fun capture(state: InsightsState?, darkTheme: Boolean = false) {
        compose.setContent { PhotosTheme(darkTheme = darkTheme) { InsightsScreen(state, { _, _ -> }, {}) } }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    private fun summary(rows: List<InsightsRow>): InsightsSummary = PhotoInsights.summarize(rows.asSequence())

    @Test
    fun cards() = capture(InsightsState(summary(rows), unread = 0, total = rows.size))

    @Test
    @Config(qualifiers = "+night")
    fun cardsDark() = capture(InsightsState(summary(rows), unread = 0, total = rows.size), darkTheme = true)

    /** Still reading the camera data; nothing rated yet: the keeper card explains P and 1–5. */
    @Test
    fun readingNotRated() {
        val unrated = rows.map { it.copy(mark = CullingMark.NONE) }
        capture(InsightsState(summary(unrated), unread = 1200, total = 1240))
    }

    @Test
    fun noCameraData() = capture(InsightsState(InsightsSummary(), unread = 0, total = 0))
}
