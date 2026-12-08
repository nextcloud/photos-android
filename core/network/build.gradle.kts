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
    api(projects.core.model)
    api(projects.core.domain)
    implementation(projects.core.logging)
    // Only this module talks to android-library; the rest of the app uses its wrappers (SPEC §4.1).
    implementation(libs.nextcloud.android.library) {
        exclude(group = "org.ogce", module = "xpp3") // unused on Android, brings an old JUnit
    }
    implementation(libs.commons.httpclient) {
        // android-library brings jcl-over-slf4j with the same classes
        exclude(group = "commons-logging", module = "commons-logging")
    }
    implementation(libs.okhttp)
    implementation(libs.nextcloud.sso)
    implementation(libs.gson)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
}

// Real-server tests run only with -Pphotos.testServer=<url> and -Pphotos.testServerTls=<url> (scripts/test-server.sh).
tasks.withType<Test>().configureEach {
    systemProperty("photos.testServer", providers.gradleProperty("photos.testServer").getOrElse(""))
    systemProperty("photos.testServerTls", providers.gradleProperty("photos.testServerTls").getOrElse(""))
    // The push proxy stand-in of scripts/test-server.sh, for PushServerIntegrationTest.
    systemProperty("photos.testPushSink", providers.gradleProperty("photos.testPushSink").getOrElse(""))
}
