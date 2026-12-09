/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** The editor's settings on this device (as iOS `UserDefaults`): "Apply Edits to the File", off by default. */
class EditorSettings @Inject constructor(@param:ApplicationContext context: Context) {
    private val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var applyToFile: Boolean
        get() = preferences.getBoolean(APPLY_TO_FILE, false)
        set(value) = preferences.edit { putBoolean(APPLY_TO_FILE, value) }

    private companion object {
        const val FILE = "editor"
        const val APPLY_TO_FILE = "applyEditsToFile"
    }
}
