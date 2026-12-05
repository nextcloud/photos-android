/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
import com.android.build.api.dsl.TestExtension
import com.nextcloud.photos.buildlogic.JAVA_VERSION
import com.nextcloud.photos.buildlogic.configureKotlin
import com.nextcloud.photos.buildlogic.configureQuality
import com.nextcloud.photos.buildlogic.libs
import com.nextcloud.photos.buildlogic.pluginId
import com.nextcloud.photos.buildlogic.version
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/** Test-only modules that instrument the app from outside, such as `:benchmark` (Macrobenchmark, SPEC §13). */
class AndroidTestConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply(libs.pluginId("android-test"))
            extensions.configure<TestExtension> {
                compileSdk = libs.version("compileSdk").toInt()
                // Baseline Profiles and Macrobenchmark's compilation modes need API 28 or newer.
                defaultConfig.minSdk = MIN_SDK
                defaultConfig.targetSdk = libs.version("targetSdk").toInt()
                defaultConfig.testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                compileOptions.sourceCompatibility = JAVA_VERSION
                compileOptions.targetCompatibility = JAVA_VERSION
            }
            configureKotlin()
            configureQuality()
        }
    }

    private companion object {
        const val MIN_SDK = 28
    }
}
