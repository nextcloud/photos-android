/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
plugins {
    alias(libs.plugins.photos.android.library)
    alias(libs.plugins.photos.android.compose)
    alias(libs.plugins.photos.hilt)
    alias(libs.plugins.photos.screenshots)
}

dependencies {
    api(projects.core.data)
    implementation(projects.core.designsystem)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.biometric.compose)
    // Videos drawn on a canvas (time-lapse, year in review): Media3 Transformer, no Play Services.
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)
    testImplementation(projects.core.testing)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
}
