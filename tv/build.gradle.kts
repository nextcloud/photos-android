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

/*
 * The Android TV app (SPEC §9, as iOS §15.3 Apple TV): its own app beside the phone app, signed in with its own app
 * password, read-only. The same flavors as the phone app; none of them needs Play Services.
 */
android {
    namespace = "com.nextcloud.photos.tv"

    defaultConfig {
        applicationId = "com.nextcloud.android.photos.tv"
    }

    flavorDimensions += "version"
    productFlavors {
        create("generic") { dimension = "version" }
        create("gplay") { dimension = "version" }
        create("dev") {
            dimension = "version"
            applicationIdSuffix = ".dev"
        }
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
    implementation(projects.core.data)
    implementation(projects.core.network)
    implementation(projects.core.logging)
    implementation(projects.core.ui)
    implementation(libs.nextcloud.android.common.ui)
    implementation(libs.coil)
    implementation(libs.coil.compose)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.tvprovider)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.zxing.core)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.datasource.okhttp)
    // Minimum versions of transitive dependencies (gradle/transitive.versions.toml)
    constraints {
        implementation(transitive.guava)
    }
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(projects.core.testing)
    testImplementation(libs.mockk)
}
