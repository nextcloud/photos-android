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
    implementation(projects.core.designsystem)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    testImplementation(projects.core.testing)
}
