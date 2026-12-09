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
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "com.nextcloud.photos"

    defaultConfig {
        applicationId = "com.nextcloud.android.photos"
        versionCode = 1
        versionName = "0.1.0"
        // Every instrumented test starts with a fresh app (no accounts), see androidTest/README
        testInstrumentationRunnerArguments["clearPackageData"] = "true"
        // The synthetic library of the benchmarks (SPEC §13); true only in the benchmark build types, see below.
        buildConfigField("boolean", "DEMO_MODE", "false")
    }

    testOptions {
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
    }

    flavorDimensions += "version"
    productFlavors {
        // F-Droid: no Play Services, UnifiedPush, no on-device ML
        create("generic") { dimension = "version" }
        // Google Play: FCM, ML Kit, Chromecast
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

    /*
     * Play Services code (Chromecast, SPEC §7.2) lives in src/gplay behind interfaces, with no-op implementations in
     * src/generic. The QA builds testers install from every PR use the gplay side (so Cast can be tested), the nightly
     * dev builds the generic one.
     */
    sourceSets {
        getByName("qa") {
            kotlin.directories.add("src/gplay/java")
            manifest.srcFile("src/gplay/AndroidManifest.xml")
        }
        getByName("dev") { kotlin.directories.add("src/generic/java") }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}

/*
 * Baseline Profile (SPEC §13): generated on an emulator by :benchmark (.github/workflows/benchmark.yml,
 * `./gradlew :app:generateQaReleaseBaselineProfile`, written to src/qaRelease/generated/baselineProfiles) and committed
 * for every flavor as src/main/baselineProfiles/baseline-prof.txt. The plugin adds the build types nonMinifiedRelease
 * (the profile is recorded there) and benchmarkRelease (release-like: not debuggable, signed with the debug key,
 * minified as release; the benchmarks measure it). No startup profile: it needs a minified (R8) release.
 */
baselineProfile {
    automaticGenerationDuringBuild = false
}

/** Only these build types may open the synthetic demo library (com.nextcloud.photos.demo). */
val demoBuildTypes = setOf("nonMinifiedRelease", "benchmarkRelease")

androidComponents {
    onVariants { variant ->
        if (variant.buildType in demoBuildTypes) {
            variant.buildConfigFields?.put(
                "DEMO_MODE",
                com.android.build.api.variant.BuildConfigField("boolean", "true", "benchmark build"),
            )
        }
    }
}

dependencies {
    // Installs the Baseline Profile on devices without Play Store (sideloaded APKs, F-Droid).
    implementation(libs.androidx.profileinstaller)
    baselineProfile(projects.benchmark)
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
    implementation(projects.feature.backup)
    implementation(projects.feature.sharing)
    implementation(projects.feature.discover)
    implementation(projects.widgets)
    implementation(projects.core.backup)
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

    // Chromecast (SPEC §7.2, §7.12) in the gplay and qa builds only
    for (flavor in listOf("gplay", "qa")) {
        add("${flavor}Implementation", libs.androidx.media3.cast)
        add("${flavor}Implementation", libs.play.services.cast.framework)
        add("${flavor}Implementation", libs.androidx.mediarouter)
    }

    testImplementation(projects.core.testing)

    // End-to-end tests on an emulator against scripts/test-server.sh (.github/workflows/emulator.yml)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.okhttp)
    androidTestUtil(libs.androidx.test.orchestrator)
    androidTestUtil(libs.androidx.test.services)
}
