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

/** The Nextcloud push proxy (the Files app's and Talk's). */
val pushProxy = "https://push-notifications.nextcloud.com"

/** BuildConfig fields of the gplay flavor's Firebase app and their Gradle properties. */
val firebaseProperties = listOf(
    "FIREBASE_APP_ID" to "photos.firebase.appId",
    "FIREBASE_API_KEY" to "photos.firebase.apiKey",
    "FIREBASE_PROJECT_ID" to "photos.firebase.projectId",
    "FIREBASE_SENDER_ID" to "photos.firebase.senderId",
)

fun gradleString(name: String, default: String): String = providers.gradleProperty(name).getOrElse(default)

android {
    namespace = "com.nextcloud.photos"

    defaultConfig {
        applicationId = "com.nextcloud.android.photos"
        // Every instrumented test starts with a fresh app (no accounts), see androidTest/README
        testInstrumentationRunnerArguments["clearPackageData"] = "true"
        // The synthetic library of the benchmarks (SPEC §13); true only in the benchmark build types, see below.
        buildConfigField("boolean", "DEMO_MODE", "false")
        // Push (SPEC §7.21): the Nextcloud push proxy, as the Files app; empty turns push through the proxy off.
        buildConfigField("String", "PUSH_PROXY", "\"${gradleString("photos.pushProxy", pushProxy)}\"")
    }

    testOptions {
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
    }

    flavorDimensions += "version"
    productFlavors {
        // F-Droid: no Play Services, UnifiedPush, no on-device ML
        create("generic") { dimension = "version" }
        // Google Play: FCM, ML Kit, Chromecast
        create("gplay") {
            dimension = "version"
            // The Firebase app of Nextcloud Photos for Firebase Cloud Messaging (SPEC §7.21). Not in the repository:
            // CI and release builds pass them as Gradle properties (secrets); without them the build has no push.
            // TODO: the Photos app's Firebase app in the push proxy's Firebase project (as com.nextcloud.client).
            firebaseProperties.forEach { (field, property) ->
                buildConfigField("String", field, "\"${gradleString(property, "")}\"")
            }
        }
        // Nightly builds
        create("dev") {
            dimension = "version"
            applicationIdSuffix = ".dev"
        }
        // CI test builds for every PR
        create("qa") {
            dimension = "version"
            applicationIdSuffix = ".qa"
            // The QA workflow (android-config) sets the pull request number here.
            versionCode = 1
        }
    }

    /*
     * Play Services code (Chromecast, SPEC §7.2) lives in src/gplay behind interfaces, with no-op implementations in
     * src/generic. The QA builds testers install from every PR use the gplay side (so Cast can be tested), the nightly
     * dev builds the generic one.
     *
     * Push (SPEC §7.21) is chosen apart from that: Firebase Cloud Messaging (src/fcm) only in gplay, which has the
     * Firebase app; generic, qa and dev push through UnifiedPush (src/unifiedpush). Their manifests are added per
     * variant below.
     */
    sourceSets {
        getByName("gplay") { kotlin.directories.add("src/fcm/java") }
        getByName("generic") { kotlin.directories.add("src/unifiedpush/java") }
        getByName("qa") {
            kotlin.directories.add("src/gplay/java")
            kotlin.directories.add("src/unifiedpush/java")
            manifest.srcFile("src/gplay/AndroidManifest.xml")
        }
        getByName("dev") {
            kotlin.directories.add("src/generic/java")
            kotlin.directories.add("src/unifiedpush/java")
        }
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
        val push = if (variant.flavorName == "gplay") "fcm" else "unifiedpush"
        variant.sources.manifests.addStaticManifestFile("src/$push/AndroidManifest.xml")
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
    implementation(projects.feature.organize)
    implementation(projects.feature.editor)
    implementation(projects.core.editing)
    implementation(projects.widgets)
    implementation(projects.shortcuts)
    implementation(projects.core.backup)
    implementation(projects.core.notifications)
    // Push (SPEC §7.21): Play Services only in gplay; UnifiedPush in the F-Droid, qa and dev builds
    "gplayImplementation"(libs.firebase.messaging)
    "gplayImplementation"(libs.play.services.base)
    "genericImplementation"(libs.unifiedpush.connector)
    "qaImplementation"(libs.unifiedpush.connector)
    "devImplementation"(libs.unifiedpush.connector)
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
    // Minimum versions of transitive dependencies (gradle/transitive.versions.toml)
    constraints {
        implementation(transitive.guava)
    }

    // Chromecast (SPEC §7.2, §7.12) in the gplay and qa builds only
    for (flavor in listOf("gplay", "qa")) {
        add("${flavor}Implementation", libs.androidx.media3.cast)
        add("${flavor}Implementation", libs.play.services.cast.framework)
        add("${flavor}Implementation", libs.androidx.mediarouter)
    }
    // Subject and people masks of the editor (SPEC §7.16): ML Kit in the gplay and qa builds only
    for (flavor in listOf("gplay", "qa")) {
        add("${flavor}Implementation", libs.mlkit.subject.segmentation)
        add("${flavor}Implementation", libs.mlkit.selfie.segmentation)
    }
    // On-device labels and text for search (SR-7, SPEC §7.20): ML Kit with bundled models in the gplay and qa builds
    for (flavor in listOf("gplay", "qa")) {
        add("${flavor}Implementation", libs.mlkit.image.labeling)
        add("${flavor}Implementation", libs.mlkit.text.recognition)
    }

    // The Wear OS app's digest over the Wearable Data Layer (SPEC §10) in the gplay and qa builds only
    for (flavor in listOf("gplay", "qa")) {
        add("${flavor}Implementation", libs.play.services.wearable)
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
