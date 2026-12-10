/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.channel

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The launcher asks a newly installed app for its channel. Receiving it starts the app, whose [TvChannel] then
 * publishes the channel as soon as there is an account; nothing else is needed here.
 */
class TvChannelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}
