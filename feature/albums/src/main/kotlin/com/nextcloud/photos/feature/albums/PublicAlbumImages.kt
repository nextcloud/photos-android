/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import com.nextcloud.photos.core.model.PublicPhoto

/**
 * Draws a public album's photo (SH-6): the app loads `publicPreview` of [photo] at most [size] pixels, without an
 * account.
 */
fun interface PublicAlbumImages {
    @Composable
    fun Image(photo: PublicPhoto, size: Int, contentScale: ContentScale, modifier: Modifier)

    companion object {
        /** Grey squares, for previews and tests. */
        val None = PublicAlbumImages { _, _, _, modifier ->
            Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
        }
    }
}
