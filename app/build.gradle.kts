/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
plugins {
    alias(libs.plugins.photos.android.application)
    alias(libs.plugins.photos.android.compose)
    alias(libs.plugins.photos.hilt)
    alias(libs.plugins.photos.screenshots)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.aboutlibraries)
}

android {
    namespace = "com.nextcloud.photos"

    defaultConfig {
        applicationId = "com.nextcloud.android.photos"
        versionCode = 1
        versionName = "0.1.0"
        // Every instrumented test starts with a fresh app (no accounts), see androidTest/README
        testInstrumentationRunnerArguments["clearPackageData"] = "true"
    }

    testOptions {
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
    }

    flavorDimensions += "version"
    productFlavors {
        // F-Droid: no Play Services, UnifiedPush, no on-device ML
        create("generic") { dimension = "version" }
        // Google Play: FCM, ML Kit
        create("gplay") { dimension = "version" }
        // Nightly builds
        create("dev") {
            dimension = "version"
            applicationIdSuffix = ".dev"
        }
        // CI test builds for every PR
        create("qa") {
            dimension = "version"
            applicationIdSuffix = ".qa"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.logging)
    implementation(projects.core.designsystem)
    implementation(projects.core.data)
    implementation(projects.core.network)
    implementation(projects.core.ui)
    implementation(projects.feature.login)
    implementation(projects.feature.settings)
    implementation(projects.feature.library)
    implementation(projects.feature.viewer)
    implementation(projects.feature.upload)
    implementation(projects.feature.albums)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    implementation(libs.nextcloud.android.common.ui)
    implementation(libs.coil)
    implementation(libs.coil.compose)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.material3.adaptive.navigation3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(projects.core.testing)

    // End-to-end tests on an emulator against scripts/test-server.sh (.github/workflows/emulator.yml)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.okhttp)
    androidTestUtil(libs.androidx.test.orchestrator)
    androidTestUtil(libs.androidx.test.services)
}
