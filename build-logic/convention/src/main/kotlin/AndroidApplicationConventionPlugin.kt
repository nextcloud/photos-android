/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
import com.android.build.api.dsl.ApplicationExtension
import com.nextcloud.photos.buildlogic.configureAndroid
import com.nextcloud.photos.buildlogic.configureQuality
import com.nextcloud.photos.buildlogic.configureRelease
import com.nextcloud.photos.buildlogic.lib
import com.nextcloud.photos.buildlogic.libs
import com.nextcloud.photos.buildlogic.pluginId
import com.nextcloud.photos.buildlogic.version
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply(libs.pluginId("android-application"))
            extensions.configure<ApplicationExtension> {
                configureAndroid(this)
                defaultConfig.targetSdk = libs.version("targetSdk").toInt()
                buildFeatures.buildConfig = true
                // Android-SingleSignOn needs java.time & co. on minSdk 26
                compileOptions.isCoreLibraryDesugaringEnabled = true
                configureRelease(this)
            }
            dependencies {
                add("coreLibraryDesugaring", libs.lib("desugar-jdk-libs"))
            }
            configureQuality()
        }
    }
}
