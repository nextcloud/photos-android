/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.BackupLedgerItem
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** What deleting one file directly did (Android 10 and older). */
sealed interface DirectDeletion {
    data object Deleted : DirectDeletion

    /** Android 10: the user has to allow it (`RecoverableSecurityException`); delete again after they did. */
    data class Ask(val request: IntentSender) : DirectDeletion

    data object Failed : DirectDeletion
}

/**
 * Removes device photos and videos, always with the system's confirmation (SPEC §7.18.8): on Android 11+ the system's
 * trash (`MediaStore.createTrashRequest`, restorable for 30 days); on Android 10 each file with the system's question
 * (`RecoverableSecurityException`); on Android 9 and older directly with `WRITE_EXTERNAL_STORAGE`. Only the content
 * URIs given are touched; nothing is removed on the server.
 */
class DeviceMediaRemover @Inject constructor(@param:ApplicationContext private val context: Context) {
    /** Removed files go to the system's trash (Android 11+) rather than being deleted. */
    val trash: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /** Android 9 and older: deleting other apps' files needs `WRITE_EXTERNAL_STORAGE`, which is not granted yet. */
    val needsWritePermission: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED

    /**
     * Android 11+: the system's requests to move [uris] to the trash, [REQUEST_CHUNK] files each (a request carries
     * its URIs through Binder). Each one asks the user.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun trashRequests(uris: List<Uri>): List<IntentSender> = uris.chunked(REQUEST_CHUNK).map {
        MediaStore.createTrashRequest(context.contentResolver, it, true).intentSender
    }

    /** Android 10 and older: deletes [uri] directly, or says how to ask the user. */
    @Suppress("InstanceOfCheckForException") // RecoverableSecurityException exists from Android 10 on only
    fun delete(uri: Uri): DirectDeletion = try {
        if (context.contentResolver.delete(uri, null, null) > 0) DirectDeletion.Deleted else DirectDeletion.Failed
    } catch (e: SecurityException) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && e is RecoverableSecurityException) {
            DirectDeletion.Ask(e.userAction.actionIntent.intentSender)
        } else {
            PhotosLog.w(TAG, "Not allowed to delete a device file", e)
            DirectDeletion.Failed
        }
    }

    companion object {
        private const val TAG = "DeviceMediaRemover"

        /** Files per system request. */
        const val REQUEST_CHUNK = 500

        /** The content URI of a ledger row's file. */
        fun uri(item: BackupLedgerItem): Uri = uri(item.volume, requireNotNull(item.mediaStoreId), item.video)

        fun uri(volume: String, id: Long, video: Boolean): Uri {
            val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            val collection = when {
                modern && video -> MediaStore.Video.Media.getContentUri(volume)
                modern -> MediaStore.Images.Media.getContentUri(volume)
                video -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            return ContentUris.withAppendedId(collection, id)
        }
    }
}
