/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
plugins {
    alias(libs.plugins.photos.android.feature)
}

dependencies {
    implementation(projects.core.data)
    // Paste Edits and presets on a selection write into the files with "Apply Edits to the File" (SPEC §7.16).
    implementation(projects.core.editing)
    implementation(projects.core.backup)
    implementation(projects.core.ui)
    implementation(projects.core.network)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.activity.compose)
    testImplementation(libs.mockk)
}
