/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.demo

import android.content.Intent
import androidx.compose.runtime.staticCompositionLocalOf
import com.nextcloud.photos.BuildConfig

/**
 * How the benchmarks open the app (SPEC §13, the `:benchmark` module), only in the benchmark build types
 * ([BuildConfig.DEMO_MODE]; the extras are ignored in every other build):
 * - [EXTRA_ITEMS]: open the synthetic library with this many photos (written once, kept for the next launches);
 * - [EXTRA_GRID]: [GRID_COMPOSE] draws "All photos" with the experimental Compose `LazyVerticalGrid` instead of the
 *   RecyclerView, to compare the two (docs/benchmarks/grid-recyclerview-vs-compose.md).
 */
data class DemoLaunch(val items: Int?, val composeGrid: Boolean) {
    companion object {
        const val EXTRA_ITEMS = "demo_items"
        const val EXTRA_GRID = "demo_grid"
        const val GRID_COMPOSE = "compose"

        /** What [intent] asks for, or null outside the benchmark builds or without the extras. */
        fun from(intent: Intent): DemoLaunch? {
            if (!BuildConfig.DEMO_MODE || !intent.hasExtra(EXTRA_ITEMS)) return null
            val items = intent.getIntExtra(EXTRA_ITEMS, 0).takeIf { it > 0 }
            return DemoLaunch(items, composeGrid = intent.getStringExtra(EXTRA_GRID) == GRID_COMPOSE)
        }
    }
}

/** Draw the All photos grid with Compose (benchmark builds only, see [DemoLaunch]). */
val LocalComposeGrid = staticCompositionLocalOf { false }
