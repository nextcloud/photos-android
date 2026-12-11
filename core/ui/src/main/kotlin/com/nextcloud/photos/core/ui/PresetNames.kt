/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nextcloud.photos.core.domain.editing.BuiltInPreset
import com.nextcloud.photos.core.domain.editing.EditPreset

/**
 * A preset's name (SPEC §7.16): the built-in ones in the user's language (by id, as iOS), the user's as they named
 * them. Shown by the editor's Presets tool and the grid's "Apply Preset" menu.
 */
@Composable
fun presetName(preset: EditPreset): String = when (preset.builtIn) {
    BuiltInPreset.VIVID -> stringResource(R.string.preset_vivid)
    BuiltInPreset.WARM -> stringResource(R.string.preset_warm)
    BuiltInPreset.COOL -> stringResource(R.string.preset_cool)
    BuiltInPreset.MATTE -> stringResource(R.string.preset_matte)
    BuiltInPreset.BLACK_AND_WHITE -> stringResource(R.string.preset_black_and_white)
    BuiltInPreset.DRAMATIC_SKY -> stringResource(R.string.preset_dramatic_sky)
    BuiltInPreset.PORTRAIT -> stringResource(R.string.preset_portrait)
    BuiltInPreset.NIGHT -> stringResource(R.string.preset_night)
    null -> preset.name
}
