/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

/**
 * Where a point of the edited picture (cropped, turned, straightened, mirrored) lies on the original, for the Erase
 * tool (SPEC §7.16, as iOS `RetouchGeometry`): the user brushes on what the editor shows, the recipe stores fractions
 * of the original. It inverts [EditGeometry.plan], which the renderer draws with, so the two stay in step.
 */
object RetouchGeometry {
    private const val SLACK = 1e-6

    /**
     * A point of the edited picture (fractions, top left origin) on an original of [width] × [height] (fractions, top
     * left origin); null when it falls outside the original.
     */
    fun originalPoint(x: Double, y: Double, edits: PhotoEdits, width: Int, height: Int): RetouchPoint? {
        if (width <= 0 || height <= 0) return null
        val plan = EditGeometry.plan(width, height, edits)
        val back = plan.transform.inverted()
        val px = x * plan.width
        val py = y * plan.height
        val ox = back.mapX(px, py) / width
        val oy = back.mapY(px, py) / height
        val range = -SLACK..1 + SLACK
        if (ox !in range || oy !in range) return null
        return RetouchPoint(ox.coerceIn(0.0, 1.0), oy.coerceIn(0.0, 1.0))
    }

    /** A point of the original (fractions) on the edited picture (fractions; outside 0…1 when the crop cut it off). */
    fun editedPoint(point: RetouchPoint, edits: PhotoEdits, width: Int, height: Int): RetouchPoint {
        val plan = EditGeometry.plan(width, height, edits)
        val px = point.x * width
        val py = point.y * height
        return RetouchPoint(
            plan.transform.mapX(px, py) / plan.width.coerceAtLeast(1),
            plan.transform.mapY(px, py) / plan.height.coerceAtLeast(1),
        )
    }
}
