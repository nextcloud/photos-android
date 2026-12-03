/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import androidx.annotation.RawRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import com.mikepenz.aboutlibraries.ui.compose.android.produceLibraries
import com.mikepenz.aboutlibraries.ui.compose.m3.LibrariesContainer
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.ThemePreviews

/** Version, licence, source code and open source licences (SPEC §7.25). */
@Composable
fun AboutScreen(appVersion: String, onBack: () -> Unit, onOpenLicenses: () -> Unit, modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    SettingsPage(title = stringResource(R.string.about_title), onBack = onBack, modifier = modifier) {
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_about)) },
                supportingContent = { Text(stringResource(R.string.about_version, appVersion)) },
                leadingContent = { Icon(Icons.Outlined.Description, contentDescription = null) },
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.about_privacy)) },
                leadingContent = { Icon(Icons.Outlined.PrivacyTip, contentDescription = null) },
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.about_source_code)) },
                supportingContent = { Text(SOURCE_URL) },
                leadingContent = { Icon(Icons.Outlined.Code, contentDescription = null) },
                modifier = Modifier.clickable { uriHandler.openUri(SOURCE_URL) },
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.about_licenses)) },
                supportingContent = { Text(stringResource(R.string.about_license)) },
                leadingContent = { Icon(Icons.Outlined.Gavel, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenLicenses),
            )
        }
    }
}

/**
 * The licences of all libraries in the app, generated at build time by the AboutLibraries plugin.
 *
 * @param librariesResource the app's generated \`R.raw.aboutlibraries\`
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesScreen(@RawRes librariesResource: Int, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val libraries by produceLibraries(librariesResource)
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.about_licenses)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        LibrariesContainer(libraries = libraries, modifier = Modifier.fillMaxSize().padding(padding))
    }
}

private const val SOURCE_URL = "https://github.com/nextcloud/photos-android"

@ThemePreviews
@Composable
private fun AboutPreview() {
    PhotosTheme { AboutScreen(appVersion = "0.1.0", onBack = {}, onOpenLicenses = {}) }
}
