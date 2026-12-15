/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
import java.util.Properties

pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    // Downloads the JDK of the Gradle daemon (gradle/gradle-daemon-jvm.properties) where it is missing
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    versionCatalogs {
        create("transitive") {
            from(files("gradle/transitive.versions.toml"))
        }
    }
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        // Robolectric's native runtime (a large jar) from Google's mirror of Maven Central: Maven Central answers 429
        // (Too Many Requests) to CI runners for it. The same files; dependency verification checks their checksums.
        maven("https://maven-central.storage-download.googleapis.com/maven2/") {
            content { includeGroup("org.robolectric") }
        }
        mavenCentral()
        maven("https://jitpack.io") {
            content { includeGroupByRegex("com\\.github\\..*") }
        }
    }
}

rootProject.name = "photos-android"

/*
 * Local development against checkouts of android-library and android-common (SPEC §4.1).
 * Set the paths in local.properties, for example:
 *   photos.localAndroidLibrary=../android-library
 *   photos.localAndroidCommon=../android-common
 */
val localProperties = Properties().apply {
    val file = file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

localProperties.getProperty("photos.localAndroidLibrary")?.let { path ->
    includeBuild(path) {
        dependencySubstitution {
            substitute(module("com.github.nextcloud:android-library")).using(project(":library"))
        }
    }
}

localProperties.getProperty("photos.localAndroidCommon")?.let { path ->
    includeBuild(path) {
        dependencySubstitution {
            substitute(module("com.github.nextcloud.android-common:core")).using(project(":core"))
            substitute(module("com.github.nextcloud.android-common:ui")).using(project(":ui"))
        }
    }
}

include(":app")
include(":benchmark")
include(":core:model")
include(":core:domain")
include(":core:designsystem")
include(":core:testing")
include(":core:database")
include(":core:data")
include(":core:network")
include(":core:logging")
include(":core:ui")
include(":core:backup")
include(":core:notifications")
include(":core:editing")
include(":feature:settings")
include(":feature:login")
include(":feature:library")
include(":feature:viewer")
include(":feature:upload")
include(":feature:albums")
include(":feature:backup")
include(":feature:sharing")
include(":feature:discover")
include(":feature:organize")
include(":feature:editor")
include(":widgets")
include(":wear")
include(":tv")
include(":shortcuts")
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")
