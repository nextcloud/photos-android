/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wear

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import com.nextcloud.photos.wear.ui.WatchApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The watch app (SPEC §10, as iOS): photo of the day, On this day and favourites from the phone's last digest. */
class WatchActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = DigestStore.get(this)
        setContent {
            val digest by store.digest.collectAsState()
            WatchApp(digest = digest, today = LocalDate.now(), photos = store::bitmap)
        }
    }

    override fun onResume() {
        super.onResume()
        // A digest the listener missed (the app was re-installed, or stopped while one came).
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { DigestSync(this@WatchActivity).pull() }.onFailure { Log.w(TAG, "No digest pulled", it) }
        }
    }

    private companion object {
        const val TAG = "WatchActivity"
    }
}
