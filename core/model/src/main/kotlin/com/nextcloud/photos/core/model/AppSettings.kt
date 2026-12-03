/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/** App settings that are not account data (SPEC §7.25). The only data allowed into Android backup (SPEC §12). */
data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val colors: ColorMode = ColorMode.SERVER,
    /** TL-6 "Stack similar photos", on by default. */
    val stackSimilar: Boolean = true,
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Accent colours from the server theme or from the device (Material You, Android 12+). */
enum class ColorMode { SERVER, DEVICE }
