/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.sharing

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.android.apps.common.testing.accessibility.framework.checks.SpeakableTextPresentCheck
import com.nextcloud.android.common.ui.network.model.NetworkResult
import com.nextcloud.android.common.ui.share.model.api.icon.Icon
import com.nextcloud.android.common.ui.share.model.api.permission.Permission
import com.nextcloud.android.common.ui.share.model.api.recipients.Recipient
import com.nextcloud.android.common.ui.share.model.api.secret.Secret
import com.nextcloud.android.common.ui.share.model.api.share.Share
import com.nextcloud.android.common.ui.share.model.api.source.Source
import com.nextcloud.android.common.ui.share.model.api.state.ShareState
import com.nextcloud.android.common.ui.share.model.api.user.User
import com.nextcloud.android.common.ui.share.repository.MockShareRepository
import com.nextcloud.android.common.ui.share.repository.ShareRepository
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.testing.accessibilityCheck
import com.nextcloud.photos.core.testing.checkAccessibility
import kotlinx.coroutines.awaitCancellation
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

/**
 * "Share via Nextcloud" (SH-7): the android-common share screen in the app's screen, with shares to people and a
 * link, none yet, a failure, links turned off by the organization, an http server and an older server; light and dark.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class NextcloudShareScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val ready = NextcloudShareUiState(
        status = NextcloudShareUiState.Status.READY,
        name = "Frog.jpg",
        sourceId = "42",
        internalLink = "https://cloud.example.com/index.php/f/42",
    )

    private val bob = recipient(Recipient.USER_RECIPIENT_CLASS, "bob", "Bob Example")
    private val family = recipient(Recipient.GROUP_RECIPIENT_CLASS, "family", "Family")
    private val link = Recipient(
        clazz = Recipient.TOKEN_RECIPIENT_CLASS,
        value = "Ab12Cd34",
        displayName = "Public link",
        secret = Secret(updatable = true, value = "Ab12Cd34", url = "https://cloud.example.com/s/Ab12Cd34"),
    )
    private val shared = listOf(share("1", bob), share("2", family), share("3", link))

    private fun screen(
        state: NextcloudShareUiState,
        repository: ShareRepository = Shares(NetworkResult.Success(shared)),
        darkTheme: Boolean = false,
    ) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                NextcloudShareScreen(state, onClose = {}) { NextcloudShares(state, repository) }
            }
        }
        compose.onRoot().captureRoboImage()
        // android-common's ShareTrailingIcon (the chevron of each share) has no label yet (android-common#1152).
        compose.checkAccessibility(accessibilityCheck(SpeakableTextPresentCheck::class.java))
    }

    @Test
    fun sharedWithPeopleAndLink() = screen(ready)

    @Test
    @Config(qualifiers = "+night")
    fun sharedWithPeopleAndLinkDark() = screen(ready, darkTheme = true)

    @Test
    fun notSharedYet() = screen(ready, Shares(NetworkResult.Success(emptyList())))

    @Test
    @Config(qualifiers = "+night")
    fun notSharedYetDark() = screen(ready, Shares(NetworkResult.Success(emptyList())), darkTheme = true)

    @Test
    fun loadFailed() = screen(ready, Shares(NetworkResult.NetworkException(IOException("offline"))))

    @Test
    fun linksTurnedOffByOrganization() = screen(ready.copy(allowLinks = false))

    @Test
    @Config(qualifiers = "+night")
    fun unencryptedServerDark() = screen(ready.copy(unencrypted = true), darkTheme = true)

    @Test
    fun loading() = screen(ready, Shares(null))

    @Test
    fun serverWithoutSharingApi() =
        screen(NextcloudShareUiState(status = NextcloudShareUiState.Status.UNAVAILABLE, name = "Frog.jpg"))

    @Test
    @Config(qualifiers = "+night")
    fun serverWithoutSharingApiDark() = screen(
        NextcloudShareUiState(status = NextcloudShareUiState.Status.UNAVAILABLE, name = "Frog.jpg"),
        darkTheme = true,
    )

    /** The shares of the photo as [result]; null never answers (loading). The rest is android-common's mock. */
    private class Shares(private val result: NetworkResult<List<Share>>?) : ShareRepository by MockShareRepository() {
        override suspend fun fetchShares(
            filterSourceTypeValue: String,
            limit: Int?,
            filterSourceTypeClass: String?,
            filterState: ShareState?,
            lastShareID: String?,
        ): NetworkResult<List<Share>> = result ?: awaitCancellation()
    }

    private fun recipient(clazz: String, value: String, name: String) = Recipient(
        clazz = clazz,
        value = value,
        displayName = name,
        icon = Icon(light = "https://cloud.example.com/avatar/$value/64"),
        secret = Secret(updatable = false),
    )

    private fun share(id: String, recipient: Recipient) = Share(
        id = id,
        owner = User(userId = "admin", displayName = "Admin", icon = Icon()),
        lastUpdated = LAST_UPDATED + id.toLong(),
        shareState = ShareState.ACTIVE,
        sources = listOf(Source(Source.NODE_SOURCE_CLASS, "42", "Frog.jpg")),
        recipients = listOf(recipient),
        properties = emptyList(),
        permissions = listOf(
            Permission(clazz = "read", displayName = "View", priority = 1, presets = listOf("view"), enabled = true),
        ),
        permissionPreset = "view",
    )

    private companion object {
        const val LAST_UPDATED = 1_765_000_000L
    }
}
