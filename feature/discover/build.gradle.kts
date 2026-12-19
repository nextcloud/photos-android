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
    implementation(projects.core.backup)
    implementation(projects.core.ui)
    implementation(projects.core.network)
    implementation(projects.core.logging)
    implementation(libs.nextcloud.android.common.ui)
    implementation(libs.maplibre.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    testImplementation(libs.mockk)
}
