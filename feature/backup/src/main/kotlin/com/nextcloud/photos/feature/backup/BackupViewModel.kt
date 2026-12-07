/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.backup.BackupAvailability
import com.nextcloud.photos.core.backup.BackupCommands
import com.nextcloud.photos.core.backup.BackupEngine
import com.nextcloud.photos.core.backup.BackupSettingsStore
import com.nextcloud.photos.core.backup.BackupStatusSource
import com.nextcloud.photos.core.backup.DeviceFolderSource
import com.nextcloud.photos.core.backup.FilesAutoUploadDetector
import com.nextcloud.photos.core.backup.FilesAutoUploadFolder
import com.nextcloud.photos.core.backup.MediaAccess
import com.nextcloud.photos.core.backup.MediaPermissionSource
import com.nextcloud.photos.core.backup.MediaPermissionState
import com.nextcloud.photos.core.backup.ServerFolders
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.domain.backup.BackupFolders
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupStatus
import com.nextcloud.photos.core.model.DateSubfolders
import com.nextcloud.photos.core.model.DeviceFolder
import com.nextcloud.photos.core.model.FilenameRules
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The steps of the setup after the first login (SPEC §7.18.1). */
enum class SetupStep { INTRO, PERMISSION, FOLDERS, DONE }

/**
 * One device folder with its backup settings.
 *
 * @param includedIn name of an enabled folder this one lies below (it is backed up with it)
 * @param files the Files app's auto upload folder found on the server for it
 */
data class FolderRow(
    val device: DeviceFolder,
    val settings: BackupFolder,
    val includedIn: String? = null,
    val files: FilesAutoUploadFolder? = null,
) {
    val key: String get() = folderKey(settings.volume, settings.relativePath)
}

fun folderKey(volume: String, relativePath: String) = "$volume:$relativePath"

/** The server folder picker of a folder's settings. */
data class RemoteFolderPicker(
    val folderKey: String,
    val path: String = "/",
    val children: List<String> = emptyList(),
    val loading: Boolean = true,
    val failure: NetworkFailure? = null,
)

data class BackupUiState(
    val settings: BackupSettings = BackupSettings(),
    val permission: MediaPermissionState = MediaPermissionState(MediaAccess.NONE, location = false),
    /** The system dialog was shown at least once (a refusal then offers the system settings). */
    val permissionAsked: Boolean = false,
    val folders: List<FolderRow> = emptyList(),
    val loadingFolders: Boolean = false,
    val filesAppInstalled: Boolean = false,
    val filesCheckFailed: Boolean = false,
    val step: SetupStep = SetupStep.INTRO,
    val picker: RemoteFolderPicker? = null,
    /** MDM `disableBackup` (SPEC §5.1). */
    val managedOff: Boolean = false,
    /** Whether backup runs at all ([BackupEngine.AVAILABLE], or the developer switch of debuggable builds). */
    val engineAvailable: Boolean = BackupEngine.AVAILABLE,
    /** The developer switch is offered (debuggable builds while the engine is not on for everyone). */
    val developerSwitch: Boolean = false,
    val developerEngine: Boolean = false,
    /** Where the backup stands, while the engine runs (SPEC §7.18.5). */
    val status: BackupStatus? = null,
    val filenameRules: FilenameRules = FilenameRules(),
    val serverMajorVersion: Int? = null,
    /** Shown in the example remote path of a folder. */
    val exampleTime: Long = 0L,
) {
    fun folder(key: String): FolderRow? = folders.firstOrNull { it.key == key }
}

/**
 * Backup setup (SPEC §7.18.1) and Settings › Backup with the per-folder settings (§7.18.2). Every change is stored at
 * once for the current account; the runs follow the settings ([com.nextcloud.photos.core.backup.BackupCoordinator]).
 * While the engine runs, it shows the status with "Back up now" and pause/resume (SPEC §7.18.5).
 */
@HiltViewModel
@Suppress("TooManyFunctions", "LongParameterList") // the sources of setup, settings and runs
class BackupViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val store: BackupSettingsStore,
    private val deviceFolders: DeviceFolderSource,
    private val permissions: MediaPermissionSource,
    private val files: FilesAutoUploadDetector,
    private val serverFolders: ServerFolders,
    features: ServerFeaturesRepository,
    managed: ManagedConfigurationRepository,
    private val availability: BackupAvailability,
    statuses: BackupStatusSource,
    private val commands: BackupCommands,
) : ViewModel() {

    private val local = MutableStateFlow(
        BackupUiState(
            permission = permissions.state(),
            filesAppInstalled = files.filesAppInstalled(),
            exampleTime = System.currentTimeMillis(),
            developerSwitch = availability.developerSwitch,
        ),
    )
    private val devices = MutableStateFlow<List<DeviceFolder>?>(null)
    private val filesFolders = MutableStateFlow<List<FilesAutoUploadFolder>>(emptyList())

    private val settings = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) flowOf(BackupSettings()) else store.settings(account.id)
    }
    private val serverFeatures = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) flowOf(null) else features.observe(account.id)
    }
    private val engine = combine(availability.enabled, availability.developerEngine) { enabled, developer ->
        enabled to developer
    }
    private val status = combine(accounts.currentAccount, availability.enabled) { account, enabled ->
        account.takeIf { enabled }
    }.flatMapLatest { account -> if (account == null) flowOf(null) else statuses.status(account.id) }

    val state: StateFlow<BackupUiState> = combine(
        local,
        settings,
        devices,
        filesFolders,
        combine(serverFeatures, managed.configuration, engine, status) { features, configuration, engine, status ->
            Extras(features, configuration.disableBackup, engine.first, engine.second, status)
        },
    ) { local, settings, devices, found, extras ->
        val features = extras.features
        local.copy(
            settings = settings,
            folders = rows(devices.orEmpty(), settings, found),
            loadingFolders = local.permission.canBackUp && devices == null,
            managedOff = extras.managedOff,
            engineAvailable = extras.engine,
            developerEngine = extras.developerEngine,
            status = extras.status,
            filenameRules = features?.filenameRules ?: FilenameRules(),
            serverMajorVersion = features?.version?.major,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), local.value)

    init {
        if (local.value.permission.canBackUp) loadFolders()
    }

    // Permissions (SPEC §7.18.1)

    /** After the system dialog or when the screen shows again (the user may have changed it in the settings). */
    fun refreshPermission(asked: Boolean = false) {
        val permission = permissions.state()
        val before = local.value.permission
        local.update {
            val step = if (it.step == SetupStep.PERMISSION &&
                permission.access == MediaAccess.FULL
            ) {
                SetupStep.FOLDERS
            } else {
                it.step
            }
            it.copy(permission = permission, permissionAsked = it.permissionAsked || asked, step = step)
        }
        if (permission.canBackUp && (devices.value == null || permission != before)) loadFolders()
    }

    // Setup steps

    /** "Start backup": on to the permission, or to the folders when access is there already. */
    fun start() = local.update {
        it.copy(step = if (it.permission.access == MediaAccess.FULL) SetupStep.FOLDERS else SetupStep.PERMISSION)
    }

    /** "Continue with selected photos" (partial access). */
    fun continueWithSelected() = local.update { it.copy(step = SetupStep.FOLDERS) }

    /** "Save": the choices are stored and the user wants backup; it starts once the engine is there. */
    fun saveSetup() {
        val folders = state.value.folders
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            store.update(account.id) { current ->
                folders.fold(current.copy(wanted = true, setUp = true)) { settings, row ->
                    settings.withFolder(row.settings)
                }
            }
            store.setOfferShown()
            local.update { it.copy(step = SetupStep.DONE) }
        }
    }

    /** "Not now" (or back) in the setup: not asked again after the first login; Settings › Backup stays. */
    fun notNow(onDone: () -> Unit) {
        viewModelScope.launch {
            accounts.currentAccount.first()?.let { account -> store.update(account.id) { it.copy(setUp = true) } }
            store.setOfferShown()
            onDone()
        }
    }

    // Settings

    fun setWanted(wanted: Boolean) = change { it.copy(wanted = wanted, setUp = true) }

    fun setWifiOnlyVideos(value: Boolean) = change { it.copy(wifiOnlyVideos = value) }

    fun setWifiOnlyPhotos(value: Boolean) = change { it.copy(wifiOnlyPhotos = value) }

    fun setChargingOnly(value: Boolean) = change { it.copy(chargingOnly = value) }

    fun setUploadExisting(value: Boolean) = change { it.copy(uploadExisting = value) }

    fun setIncludeEdited(value: Boolean) = change { it.copy(includeEdited = value) }

    fun setShowInLibrary(value: Boolean) = change { it.copy(showInLibrary = value) }

    // Runs (SPEC §7.18.5)

    /** The developer switch of debuggable builds: runs the backup engine for testing. */
    fun setDeveloperEngine(on: Boolean) {
        viewModelScope.launch { availability.setDeveloperEngine(on) }
    }

    fun backUpNow() = command { commands.backUpNow(it) }

    fun pause() = command { commands.pause(it) }

    fun resume() = command { commands.resume(it) }

    private fun command(block: suspend (AccountId) -> Unit) {
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            block(account.id)
        }
    }

    // Folders (SPEC §7.18.2)

    fun setFolderEnabled(key: String, enabled: Boolean) = changeFolder(key) { it.copy(enabled = enabled) }

    fun setFolderPhotos(key: String, photos: Boolean) = changeFolder(key) { it.copy(photos = photos) }

    fun setFolderVideos(key: String, videos: Boolean) = changeFolder(key) { it.copy(videos = videos) }

    fun setDateSubfolders(key: String, rule: DateSubfolders) = changeFolder(key) { folder ->
        folder.copy(dateSubfolders = rule).withFilesMatch(state.value.folder(key)?.files)
    }

    fun setRemotePath(key: String, path: String) = changeFolder(key) { folder ->
        folder.copy(remotePath = path).withFilesMatch(state.value.folder(key)?.files)
    }

    /** "Use the same folder": the remote folder and date layout the Files app's auto upload has on the server. */
    fun useFilesFolder(key: String) {
        val found = state.value.folder(key)?.files ?: return
        changeFolder(key) {
            it.copy(remotePath = found.remotePath, dateSubfolders = found.dateSubfolders, sameAsFilesApp = true)
        }
    }

    fun filesAppIntent(): Intent? = files.filesAppIntent()

    /** Looks for the Files app's auto upload folders again (after a failure). */
    fun retryFilesCheck() = devices.value?.let { detect(it) }

    // Server folder picker

    fun openPicker(key: String) = browse(key, "/")

    fun closePicker() = local.update { it.copy(picker = null) }

    fun browse(key: String, path: String) {
        local.update { it.copy(picker = RemoteFolderPicker(folderKey = key, path = path)) }
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val result = runCatching { serverFolders.subfolders(account, path) }
            result.exceptionOrNull()?.let {
                if (it is CancellationException) throw it
                PhotosLog.w(TAG, "Listing folders failed", it)
            }
            val failure = result.exceptionOrNull()?.let { (it as? NetworkException)?.failure ?: NetworkFailure.OTHER }
            local.update { state ->
                state.copy(
                    picker = state.picker?.takeIf { it.path == path && it.folderKey == key }
                        ?.copy(children = result.getOrDefault(emptyList()), loading = false, failure = failure),
                )
            }
        }
    }

    fun browseUp() {
        val picker = local.value.picker ?: return
        browse(picker.folderKey, picker.path.substringBeforeLast('/').ifEmpty { "/" })
    }

    fun usePicked() {
        val picker = local.value.picker ?: return
        local.update { it.copy(picker = null) }
        if (picker.path != "/") setRemotePath(picker.folderKey, picker.path)
    }

    // Internals

    private fun loadFolders() {
        viewModelScope.launch {
            val found = runCatching { deviceFolders.folders() }
                .onFailure { if (it is CancellationException) throw it }
                .getOrDefault(emptyList())
            devices.value = found
            detect(found)
        }
    }

    private fun detect(found: List<DeviceFolder>) {
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val result = runCatching { files.detect(account, found.map { it.name }) }
            result.exceptionOrNull()?.let {
                if (it is CancellationException) throw it
                PhotosLog.w(TAG, "Checking the Files app's folders failed", it)
            }
            filesFolders.value = result.getOrDefault(emptyList())
            local.update { it.copy(filesCheckFailed = result.isFailure) }
        }
    }

    private fun rows(devices: List<DeviceFolder>, settings: BackupSettings, found: List<FilesAutoUploadFolder>) =
        BackupFolders.ordered(devices).map { device ->
            FolderRow(
                device = device,
                settings = settings.folder(device),
                includedIn = BackupFolders.includedIn(device, settings, devices)?.name,
                files = found.firstOrNull { it.name == device.name },
            )
        }

    private fun change(block: (BackupSettings) -> BackupSettings) {
        viewModelScope.launch {
            val account: Account = accounts.currentAccount.first() ?: return@launch
            store.update(account.id, block)
        }
    }

    private fun changeFolder(key: String, block: (BackupFolder) -> BackupFolder) {
        viewModelScope.launch {
            val account: Account = accounts.currentAccount.first() ?: return@launch
            val row = state.map { it.folder(key) }.first() ?: return@launch
            store.update(account.id) { settings -> settings.withFolder(block(settings.folder(row.device))) }
        }
    }

    /** Whether the folder still matches what the Files app uses, after the user changed it. */
    private fun BackupFolder.withFilesMatch(found: FilesAutoUploadFolder?) =
        copy(sameAsFilesApp = found != null && remotePath == found.remotePath && dateSubfolders == found.dateSubfolders)

    private data class Extras(
        val features: ServerFeatures?,
        val managedOff: Boolean,
        val engine: Boolean,
        val developerEngine: Boolean,
        val status: BackupStatus?,
    )

    private companion object {
        const val TAG = "Backup"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
