/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * The synthetic library of the benchmark builds (SPEC §13; the app's `com.nextcloud.photos.demo`): an account on
 * [DEMO_SERVER_URL] is never synced or probed, and its previews are drawn on the device. No real server has this
 * address (`.invalid`, RFC 2606), so a signed-in account can never be one.
 */
const val DEMO_SERVER_URL = "https://photos.demo.invalid"

/** This is the benchmark builds' synthetic account: nothing may go to its server. */
val Account.isDemo: Boolean
    get() = serverUrl == DEMO_SERVER_URL
