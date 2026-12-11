/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.GradleException
import org.gradle.api.Project

/**
 * Version and release signing of the phone, TV and Wear apps (docs/RELEASE.md).
 *
 * The version is `photos.version` (major.minor.patch) and `photos.versionBuild` in gradle.properties. The version code
 * follows nextcloud/android: major × 10 000 000 + minor × 10 000 + patch × 100 + build, with build 0–89 for betas and
 * release candidates and 90–99 for the final release (1.2.3 final = 10 020 390).
 */
fun Project.configureRelease(android: ApplicationExtension) {
    val version = providers.gradleProperty("photos.version").get()
    val build = providers.gradleProperty("photos.versionBuild").get().toInt()
    android.defaultConfig.versionName = version
    android.defaultConfig.versionCode = versionCode(version, build)

    // Release signing only when all four properties are given (release workflow: secrets); otherwise release builds
    // are unsigned. Never put these into the repository.
    val signing = SIGNING_PROPERTIES.map { providers.gradleProperty(it).orNull }
    if (signing.all { it != null }) {
        val (storeFile, storePassword, keyAlias, keyPassword) = signing.map { it!! }
        val release = android.signingConfigs.create("release") {
            this.storeFile = file(storeFile)
            this.storePassword = storePassword
            this.keyAlias = keyAlias
            this.keyPassword = keyPassword
        }
        android.buildTypes.getByName("release").signingConfig = release
    }
}

private val SIGNING_PROPERTIES = listOf(
    "photos.signing.storeFile",
    "photos.signing.storePassword",
    "photos.signing.keyAlias",
    "photos.signing.keyPassword",
)

private const val MAJOR_FACTOR = 10_000_000
private const val MINOR_FACTOR = 10_000
private const val PATCH_FACTOR = 100
private const val MAX_MINOR = 999
private const val MAX_PATCH = 99
private const val MAX_BUILD = 99
private const val MAX_MAJOR = 99

fun versionCode(version: String, build: Int): Int {
    val parts = version.split('.').map { it.toIntOrNull() }
    if (parts.size != 3 || parts.any { it == null }) throw GradleException("photos.version must be major.minor.patch")
    val (major, minor, patch) = parts.map { it!! }
    if (major !in 0..MAX_MAJOR || minor !in 0..MAX_MINOR || patch !in 0..MAX_PATCH || build !in 0..MAX_BUILD) {
        throw GradleException("Version $version build $build is out of the version code scheme")
    }
    return major * MAJOR_FACTOR + minor * MINOR_FACTOR + patch * PATCH_FACTOR + build
}
