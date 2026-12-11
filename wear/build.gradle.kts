/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
plugins {
    alias(libs.plugins.photos.android.application)
    alias(libs.plugins.photos.android.compose)
    alias(libs.plugins.photos.screenshots)
}

/*
 * The Wear OS app (SPEC §10): photo of the day and On this day in the app, a tile and a complication, from what the
 * phone app sends over the Wearable Data Layer. The Data Layer needs Play Services, so there is no generic (F-Droid)
 * flavor; the Data Layer also needs the phone app's application id, hence the same id and suffixes.
 */
/** Added to the phone's version code (build-logic Release.kt); stays below Play's limit of 2 100 000 000. */
val wearVersionOffset = 1_000_000_000

android {
    namespace = "com.nextcloud.photos.wear"

    defaultConfig {
        applicationId = "com.nextcloud.android.photos"
        // Wear OS 3
        minSdk = 30
        // Same application id as the phone app, so Google Play needs a version code of its own (docs/RELEASE.md).
        versionCode = versionCode!! + wearVersionOffset
    }

    flavorDimensions += "version"
    productFlavors {
        create("gplay") { dimension = "version" }
        // CI test builds, next to the phone's QA build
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
    implementation(projects.core.domain)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.wear.compose.material3)
    implementation(libs.androidx.wear.compose.foundation)
    implementation(libs.androidx.wear.tiles)
    implementation(libs.androidx.wear.protolayout)
    implementation(libs.androidx.wear.protolayout.material3)
    implementation(libs.androidx.wear.complications.data.source.ktx)
    implementation(libs.androidx.concurrent.futures.ktx)
    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(projects.core.testing)
}
