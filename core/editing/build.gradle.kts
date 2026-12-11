/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
plugins {
    alias(libs.plugins.photos.android.library)
    alias(libs.plugins.photos.hilt)
}

dependencies {
    api(projects.core.domain)
    // Writing edits into files (EditedFileSaver): originals, versions, uploads and the library's sync.
    implementation(projects.core.data)
    implementation(projects.core.logging)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
}

// Robolectric's native graphics (real Skia): bitmaps, canvases and AGSL runtime shaders render as on a device.
tasks.withType<Test>().configureEach {
    systemProperty("robolectric.graphicsMode", "NATIVE")
}
