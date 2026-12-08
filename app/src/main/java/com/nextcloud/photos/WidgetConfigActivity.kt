/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.nextcloud.photos.core.data.applock.AppLock
import com.nextcloud.photos.widgets.config.WidgetConfigRoute
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * The configuration of a home screen widget (SPEC §7.22): the launcher opens it when a photo frame, On this day or
 * album widget is added (before Android 12) and when it is set up again. It shows nothing of the library while app
 * lock is on.
 */
@AndroidEntryPoint
class WidgetConfigActivity : ComponentActivity() {
    @Inject
    lateinit var appLock: AppLock

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        // Closing without "Done" does not add the widget.
        setResult(Activity.RESULT_CANCELED, result)
        setContent {
            ActivityTheme(window, appLock) {
                WidgetConfigRoute(
                    onDone = {
                        setResult(Activity.RESULT_OK, result)
                        finish()
                    },
                    onClose = ::finish,
                )
            }
        }
    }
}
