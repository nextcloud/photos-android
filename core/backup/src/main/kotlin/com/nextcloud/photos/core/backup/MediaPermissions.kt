/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** How much of the device's photos and videos the app may read. */
enum class MediaAccess {
    /** All photos and videos ("Allow all"). */
    FULL,

    /**
     * Only what the user picked ("Select photos", Android 14+), or only photos or only videos: backup sees just those,
     * and new photos only when the user adds them (SPEC §7.18.1).
     */
    PARTIAL,

    NONE,
}

/**
 * @param location the app may read the GPS position in the photos (`ACCESS_MEDIA_LOCATION`, Android 10+), so uploads
 *   keep it; without it Android removes the position from what the app reads
 */
data class MediaPermissionState(val access: MediaAccess, val location: Boolean) {
    val canBackUp: Boolean get() = access != MediaAccess.NONE
}

/**
 * The media permissions of backup (SPEC §7.18.1): `READ_MEDIA_IMAGES` + `READ_MEDIA_VIDEO` on Android 13+ (with
 * `READ_MEDIA_VISUAL_USER_SELECTED`, so Android 14+ offers "Select photos" as partial access), `READ_EXTERNAL_STORAGE`
 * up to Android 12, and `ACCESS_MEDIA_LOCATION` (Android 10+) to keep GPS in the uploads. Both flavors alike.
 */
object MediaPermissions {
    private const val ANDROID_10 = Build.VERSION_CODES.Q
    private const val ANDROID_13 = Build.VERSION_CODES.TIRAMISU
    private const val ANDROID_14 = Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    /** `Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED` (API 34). */
    const val READ_MEDIA_VISUAL_USER_SELECTED = "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
    const val READ_MEDIA_IMAGES = "android.permission.READ_MEDIA_IMAGES"
    const val READ_MEDIA_VIDEO = "android.permission.READ_MEDIA_VIDEO"

    /** What the setup asks for at once on Android [sdk]. */
    fun requested(sdk: Int = Build.VERSION.SDK_INT): List<String> = buildList {
        if (sdk >= ANDROID_13) {
            add(READ_MEDIA_IMAGES)
            add(READ_MEDIA_VIDEO)
            if (sdk >= ANDROID_14) add(READ_MEDIA_VISUAL_USER_SELECTED)
        } else {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (sdk >= ANDROID_10) add(Manifest.permission.ACCESS_MEDIA_LOCATION)
    }

    /** The state on Android [sdk], given which permissions are granted. */
    fun state(sdk: Int, granted: (String) -> Boolean): MediaPermissionState {
        val access = if (sdk >= ANDROID_13) {
            val images = granted(READ_MEDIA_IMAGES)
            val videos = granted(READ_MEDIA_VIDEO)
            when {
                images && videos -> MediaAccess.FULL
                images || videos -> MediaAccess.PARTIAL
                sdk >= ANDROID_14 && granted(READ_MEDIA_VISUAL_USER_SELECTED) -> MediaAccess.PARTIAL
                else -> MediaAccess.NONE
            }
        } else if (granted(Manifest.permission.READ_EXTERNAL_STORAGE)) {
            MediaAccess.FULL
        } else {
            MediaAccess.NONE
        }
        val location =
            sdk < ANDROID_10 || (access != MediaAccess.NONE && granted(Manifest.permission.ACCESS_MEDIA_LOCATION))
        return MediaPermissionState(access, location)
    }

    /** The current state of this app. */
    fun state(context: Context, sdk: Int = Build.VERSION.SDK_INT): MediaPermissionState = state(sdk) { permission ->
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}

/** The app's media permission state now (a seam for tests). */
fun interface MediaPermissionSource {
    fun state(): MediaPermissionState
}

class AndroidMediaPermissionSource @Inject constructor(@param:ApplicationContext private val context: Context) :
    MediaPermissionSource {
    override fun state(): MediaPermissionState = MediaPermissions.state(context)
}
