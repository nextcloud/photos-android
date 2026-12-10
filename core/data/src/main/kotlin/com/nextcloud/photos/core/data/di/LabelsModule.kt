/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.di

import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.labels.ContentLabelScheduler
import com.nextcloud.photos.core.data.labels.ContentLabelWorkCleanup
import com.nextcloud.photos.core.data.labels.WorkManagerContentLabelScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/**
 * On-device labels and text for search (SR-7); the app provides the recognizer (`ContentRecognizer`: ML Kit in
 * gplay, none in generic) and the cached previews (`LabelPreviews`).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class LabelsModule {
    @Binds
    abstract fun contentLabelScheduler(impl: WorkManagerContentLabelScheduler): ContentLabelScheduler

    @Binds
    @IntoSet
    abstract fun contentLabelCleanup(impl: ContentLabelWorkCleanup): AccountCleanup
}
