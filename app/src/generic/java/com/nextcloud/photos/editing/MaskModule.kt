/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.editing

import com.nextcloud.photos.core.editing.MaskSegmenter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** No subject or people masks without Google's libraries (F-Droid); the sky is found everywhere (SPEC §7.16). */
@Module
@InstallIn(SingletonComponent::class)
object MaskModule {
    @Provides
    fun maskSegmenter(): MaskSegmenter = MaskSegmenter.None
}
