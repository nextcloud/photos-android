/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.labels

import android.graphics.Bitmap
import com.nextcloud.photos.core.data.labels.ContentRecognizer
import com.nextcloud.photos.core.data.labels.Recognition
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * No on-device recognition without Google Play services (F-Droid, SPEC §7.20): Settings does not offer "Recognize
 * what's in photos", and search finds photos by everything else the index has.
 */
object NoContentRecognizer : ContentRecognizer {
    override val isAvailable: Boolean = false

    override suspend fun recognize(picture: Bitmap): Recognition = Recognition(emptyList(), emptyList())
}

@Module
@InstallIn(SingletonComponent::class)
object ContentRecognizerModule {
    @Provides
    fun contentRecognizer(): ContentRecognizer = NoContentRecognizer
}
