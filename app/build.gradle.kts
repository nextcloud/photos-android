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
    implementation(projects.feature.login)
    implementation(projects.feature.settings)
    implementation(libs.nextcloud.android.common.ui)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(projects.core.testing)
}
