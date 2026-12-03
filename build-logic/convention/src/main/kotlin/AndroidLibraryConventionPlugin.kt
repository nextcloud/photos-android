/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
import com.android.build.api.dsl.LibraryExtension
import com.nextcloud.photos.buildlogic.configureAndroid
import com.nextcloud.photos.buildlogic.configureQuality
import com.nextcloud.photos.buildlogic.libs
import com.nextcloud.photos.buildlogic.pluginId
import com.nextcloud.photos.buildlogic.version
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply(libs.pluginId("android-library"))
            extensions.configure<LibraryExtension> {
                configureAndroid(this)
                lint.targetSdk = libs.version("targetSdk").toInt()
                testOptions.targetSdk = libs.version("targetSdk").toInt()
                // Namespace from the module path, for example :core:network -> com.nextcloud.photos.core.network
                namespace = "com.nextcloud.photos" + path.replace(':', '.').replace('-', '_')
            }
            configureQuality()
        }
    }
}
