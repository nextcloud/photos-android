/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.editing

import com.nextcloud.photos.core.editing.MaskSegmenter
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Subject and people masks with ML Kit (SPEC §7.16). */
@Module
@InstallIn(SingletonComponent::class)
abstract class MaskModule {
    @Binds
    abstract fun maskSegmenter(impl: MlKitSegmenter): MaskSegmenter
}
