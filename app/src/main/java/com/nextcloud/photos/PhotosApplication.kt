/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos

import android.app.Application
import com.nextcloud.photos.core.logging.PhotosLog
import dagger.hilt.android.HiltAndroidApp
import java.io.File

@HiltAndroidApp
class PhotosApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        PhotosLog.init(File(filesDir, "logs"))
        PhotosLog.i("App", "Started ${BuildConfig.VERSION_NAME} (${BuildConfig.FLAVOR})")
    }
}
