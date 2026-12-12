/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.di

import android.graphics.Bitmap
import com.nextcloud.photos.core.data.cleanup.SimilarityPreviews
import com.nextcloud.photos.core.data.labels.ContentRecognizer
import com.nextcloud.photos.core.data.labels.LabelPreviews
import com.nextcloud.photos.core.data.labels.Recognition
import com.nextcloud.photos.core.data.people.BirthdayReminders
import com.nextcloud.photos.core.domain.cleanup.GreyPicture
import com.nextcloud.photos.core.model.Account
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * The TV is read-only and has no clean-up or on-device labels (SPEC §9; its search reads the index only): the phone's
 * workers for on-device labels and similar photos are in the shared data layer, so they get inputs that make them do
 * nothing.
 */
@Module
@InstallIn(SingletonComponent::class)
object TvUnusedModule {
    @Provides
    fun contentRecognizer(): ContentRecognizer = object : ContentRecognizer {
        override val isAvailable: Boolean = false

        override suspend fun recognize(picture: Bitmap): Recognition = Recognition(emptyList(), emptyList())
    }

    /** The TV shows no notifications: birthdays read after a sync plan no reminders. */
    @Provides
    fun birthdayReminders(): BirthdayReminders = BirthdayReminders { }

    @Provides
    fun labelPreviews(): LabelPreviews = object : LabelPreviews {
        override suspend fun cached(account: Account, fileId: Long, etag: String): Bitmap? = null
    }

    @Provides
    fun similarityPreviews(): SimilarityPreviews = object : SimilarityPreviews {
        override suspend fun grey(
            account: Account,
            fileId: Long,
            etag: String,
            longEdge: Int,
            fetch: Boolean,
        ): GreyPicture? = null
    }
}
