/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.designsystem

/** The one action of an empty or error state ("Sync now", "Try again", "Open settings", SPEC §6.3). */
data class StateAction(val label: String, val onClick: () -> Unit)
