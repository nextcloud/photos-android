/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.designsystem

import android.os.Build
import androidx.annotation.ColorInt
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.nextcloud.android.common.ui.theme.MaterialSchemes
import com.nextcloud.android.common.ui.util.extensions.toColorScheme

/** Nextcloud blue, used until the server theme is known (and for the login screens). */
@ColorInt
const val NEXTCLOUD_BLUE: Int = 0xFF0082C9.toInt()

/** Where the accent colours come from (SPEC §6.2, Settings › Theme). */
enum class ColorSource {
    /** The primary colour of the server theme, through android-common [MaterialSchemes]. */
    SERVER,

    /** Material You colours of the device (Android 12+). Falls back to [SERVER] on older devices. */
    DYNAMIC,
}

/**
 * The app theme: Material 3 Expressive with the colour scheme of the server theme or the device.
 *
 * @param serverColor primary colour of the server theme, [NEXTCLOUD_BLUE] when unknown
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PhotosTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    @ColorInt serverColor: Int = NEXTCLOUD_BLUE,
    colorSource: ColorSource = ColorSource.SERVER,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val useDynamic = colorSource == ColorSource.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val colorScheme = when {
        useDynamic && darkTheme -> dynamicDarkColorScheme(context)
        useDynamic -> dynamicLightColorScheme(context)
        else -> remember(serverColor, darkTheme) { serverColorScheme(serverColor, darkTheme) }
    }
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}

/** Light or dark Material colour scheme derived from a server colour. */
fun serverColorScheme(@ColorInt serverColor: Int, darkTheme: Boolean): ColorScheme {
    val schemes = MaterialSchemes.fromColor(serverColor)
    return if (darkTheme) schemes.darkScheme.toColorScheme() else schemes.lightScheme.toColorScheme()
}
