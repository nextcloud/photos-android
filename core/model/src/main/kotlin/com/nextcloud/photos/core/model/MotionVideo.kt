/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * The video embedded at the end of an Android motion photo (SPEC §5.4): [length] bytes from [offset] of the file,
 * a complete MP4 of its own.
 */
data class MotionVideo(val offset: Long, val length: Long)
