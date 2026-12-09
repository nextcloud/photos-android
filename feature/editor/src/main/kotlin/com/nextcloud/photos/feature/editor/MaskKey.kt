/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import com.nextcloud.photos.core.domain.editing.MaskAdjustment
import com.nextcloud.photos.core.domain.editing.MaskTarget

/** A mask as far as where it lies: its kind and whether it is inverted (its adjustments do not move it). */
internal data class MaskKey(val target: MaskTarget, val inverted: Boolean)

internal val MaskAdjustment.key: MaskKey get() = MaskKey(target, inverted)
