/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import com.nextcloud.photos.core.model.FilmChoice

/** What the film's controls and keys do. */
internal class FilmActions(
    val onPlayPause: () -> Unit,
    val onPrevious: () -> Unit,
    val onNext: () -> Unit,
    val onMute: () -> Unit,
    val onClose: () -> Unit,
    val onSeek: (Double) -> Unit,
    val onReplay: () -> Unit,
    val onChoose: (FilmChoice) -> Unit,
    /** Export video; null where the film cannot be exported (previews). */
    val onExport: (() -> Unit)?,
)
