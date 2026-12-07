/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
plugins {
    alias(libs.plugins.photos.android.library)
    alias(libs.plugins.photos.hilt)
    alias(libs.plugins.kotlin.serialization)
}

// Backup (SPEC §7.18): media permissions, device folders, settings, Files app detection, the ledger and its MediaStore
// scanner, duplicate protection. The runs (uploads) follow in a later M3 pull request.
dependencies {
    api(projects.core.data)
    implementation(projects.core.database)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(projects.core.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.work.testing)
}

// Real-server tests run only with -Pphotos.testServer=<url> (scripts/test-server.sh).
tasks.withType<Test>().configureEach {
    systemProperty("photos.testServer", providers.gradleProperty("photos.testServer").getOrElse(""))
}
