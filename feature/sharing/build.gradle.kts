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
    implementation(projects.core.ui)
    implementation(projects.core.network)
    implementation(projects.core.logging)
    // The share screen of the Sharing app's API (SPEC §7.6 SH-7, §15.2)
    implementation(libs.nextcloud.android.common.ui)
    implementation(libs.okhttp)
    implementation(libs.androidx.compose.material.icons.extended)
}

// The real-server test runs only with -Pphotos.testServer=<url> (scripts/test-server.sh) and skips itself unless the
// server has the Sharing API (Nextcloud 36+).
tasks.withType<Test>().configureEach {
    systemProperty("photos.testServer", providers.gradleProperty("photos.testServer").getOrElse(""))
}
