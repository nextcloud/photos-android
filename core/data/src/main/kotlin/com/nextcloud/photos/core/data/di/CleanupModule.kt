/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.di

import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.cleanup.SimilarScheduler
import com.nextcloud.photos.core.data.cleanup.SimilarWorkCleanup
import com.nextcloud.photos.core.data.cleanup.WorkManagerSimilarScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** Clean up's similar shots (SPEC §7.15); the app provides the previews (`SimilarityPreviews`). */
@Module
@InstallIn(SingletonComponent::class)
abstract class CleanupModule {
    @Binds
    abstract fun similarScheduler(impl: WorkManagerSimilarScheduler): SimilarScheduler

    @Binds
    @IntoSet
    abstract fun similarCleanup(impl: SimilarWorkCleanup): AccountCleanup
}
