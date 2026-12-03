/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.buildlogic

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmCompilerOptions
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

internal val JAVA_VERSION = JavaVersion.VERSION_21
internal val JVM_TARGET = JvmTarget.JVM_21

/** Settings shared by the app and every Android library module. */
internal fun Project.configureAndroid(android: CommonExtension) {
    android.compileSdk = libs.version("compileSdk").toInt()
    android.defaultConfig.minSdk = libs.version("minSdk").toInt()
    android.defaultConfig.testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    android.compileOptions.sourceCompatibility = JAVA_VERSION
    android.compileOptions.targetCompatibility = JAVA_VERSION
    android.testOptions.unitTests.isIncludeAndroidResources = true
    android.testOptions.unitTests.isReturnDefaultValues = true
    android.lint.apply {
        abortOnError = true
        warningsAsErrors = false
        checkDependencies = false
        lintConfig = rootProject.file("lint.xml")
        // Translations come from Transifex.
        disable += "MissingTranslation"
    }
    android.packaging.resources.excludes += setOf(
        "META-INF/AL2.0",
        "META-INF/LGPL2.1",
        "META-INF/LICENSE.md",
        "META-INF/LICENSE-notice.md",
        "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
    )
    configureKotlin()
    dependencies {
        add("testImplementation", libs.lib("junit"))
        add("testImplementation", libs.lib("kotlinx-coroutines-test"))
        add("testImplementation", libs.lib("turbine"))
        add("testImplementation", libs.lib("mockk"))
    }
}

internal fun Project.configureKotlin() {
    tasks.withType(KotlinJvmCompile::class.java).configureEach {
        compilerOptions {
            configureCompilerOptions()
        }
    }
}

private fun KotlinJvmCompilerOptions.configureCompilerOptions() {
    jvmTarget.set(JVM_TARGET)
}

