/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import com.nextcloud.photos.core.model.DateSubfolders

/** The actions of the setup step, as callbacks (the screen is stateless). */
data class BackupSetupActions(
    val onStart: () -> Unit = {},
    val onNotNow: () -> Unit = {},
    val onRequestPermission: () -> Unit = {},
    val onContinueWithSelected: () -> Unit = {},
    val onFolderEnabled: (String, Boolean) -> Unit = { _, _ -> },
    val onUseFilesFolder: (String) -> Unit = {},
    val onOpenFiles: (() -> Unit)? = null,
    val onRetryFilesCheck: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onDone: () -> Unit = {},
)

/** The actions of Settings › Backup. */
data class BackupSettingsActions(
    val onBack: () -> Unit = {},
    val onWanted: (Boolean) -> Unit = {},
    val onRequestPermission: () -> Unit = {},
    val onOpenFolder: (String) -> Unit = {},
    val onFolderEnabled: (String, Boolean) -> Unit = { _, _ -> },
    val onWifiOnlyVideos: (Boolean) -> Unit = {},
    val onWifiOnlyPhotos: (Boolean) -> Unit = {},
    val onChargingOnly: (Boolean) -> Unit = {},
    val onUploadExisting: (Boolean) -> Unit = {},
    val onIncludeEdited: (Boolean) -> Unit = {},
    val onOpenFiles: (() -> Unit)? = null,
    val onDeveloperEngine: (Boolean) -> Unit = {},
    val onBackUpNow: () -> Unit = {},
    val onPause: () -> Unit = {},
    val onResume: () -> Unit = {},
)

/** The actions of one folder's settings. */
data class BackupFolderActions(
    val onBack: () -> Unit = {},
    val onEnabled: (Boolean) -> Unit = {},
    val onPhotos: (Boolean) -> Unit = {},
    val onVideos: (Boolean) -> Unit = {},
    val onDateSubfolders: (DateSubfolders) -> Unit = {},
    val onChooseRemote: () -> Unit = {},
    val onDefaultRemote: () -> Unit = {},
    val onUseFilesFolder: () -> Unit = {},
    val onBrowse: (String) -> Unit = {},
    val onBrowseUp: () -> Unit = {},
    val onUsePicked: () -> Unit = {},
    val onClosePicker: () -> Unit = {},
)
