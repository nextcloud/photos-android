/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

/*
 * Macrobenchmarks and the Baseline Profile generator (SPEC §13). They drive the app's synthetic demo library, so no
 * server is needed. Run on a device or emulator:
 *   ./gradlew :app:generateQaReleaseBaselineProfile
 *   ./gradlew :benchmark:connectedQaBenchmarkReleaseAndroidTest
 * See docs/benchmarks/ and .github/workflows/benchmark.yml.
 */
plugins {
    alias(libs.plugins.photos.android.test)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "com.nextcloud.photos.benchmark"
    targetProjectPath = ":app"

    // The same flavors as the app; the benchmarks and the profile use qa (CI builds, own application id).
    flavorDimensions += "version"
    productFlavors {
        create("generic") {
            dimension = "version"
            buildConfigField("String", "TARGET_PACKAGE", "\"com.nextcloud.android.photos\"")
        }
        create("gplay") {
            dimension = "version"
            buildConfigField("String", "TARGET_PACKAGE", "\"com.nextcloud.android.photos\"")
        }
        create("dev") {
            dimension = "version"
            buildConfigField("String", "TARGET_PACKAGE", "\"com.nextcloud.android.photos.dev\"")
        }
        create("qa") {
            dimension = "version"
            buildConfigField("String", "TARGET_PACKAGE", "\"com.nextcloud.android.photos.qa\"")
        }
    }
    buildFeatures.buildConfig = true

    // Measures the app as installed, so the test APK instruments itself.
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

baselineProfile {
    useConnectedDevices = true
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.test.uiautomator)
}
