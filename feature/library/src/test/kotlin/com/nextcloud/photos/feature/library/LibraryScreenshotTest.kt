/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.android.apps.common.testing.accessibility.framework.checks.TouchTargetSizeCheck
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.model.CullingFilter
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.CullingMark
import com.nextcloud.photos.core.model.DeviceBackup
import com.nextcloud.photos.core.model.DeviceMediaIds
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.NetworkFailure.UNREACHABLE
import com.nextcloud.photos.core.testing.accessibilityCheck
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.core.ui.CullingUiState
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class LibraryScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val entries = (0 until 23).map { i ->
        TimelineEntry(
            fileId = 100L - i,
            captureTime = ZonedDateTime.of(2025, 6, 20 - i / 6, 12, 0, 0, 0, ZoneOffset.UTC).toEpochSecond(),
            kind = if (i % 7 == 3) MediaKind.VIDEO else MediaKind.IMAGE,
            mimeType = "image/jpeg",
            etag = "e$i",
            width = 4000,
            height = 3000,
            favorite = i % 5 == 0,
            isLivePhoto = i % 9 == 4,
            blurHash = null,
            // Every eighth photo is a stack of three copies (TL-6 badge).
            stackMembers = if (i % 8 == 1) listOf(1000L + i, 2000L + i) else emptyList(),
            // Video durations once read (§6.4): 0:42, 1:05:03, and one still unknown; one Android motion photo.
            durationMs = DURATIONS[i],
            isMotionPhoto = i == 6,
        )
    }
    private val items = TimelineSections.flatten(TimelineSections.group(entries, Grouping.DAY, ZoneOffset.UTC))
    private val offlineItems = TimelineSections.flatten(
        TimelineSections.group(
            entries.mapIndexed { i, entry -> entry.copy(availableOffline = i % 3 == 0, offlinePinned = i % 3 == 0) },
            Grouping.DAY,
            ZoneOffset.UTC,
        ),
    )

    /** Every fourth photo is on the device only and not backed up yet (SPEC §7.18.7): one uploads, one failed. */
    private val deviceItems = TimelineSections.flatten(
        TimelineSections.group(
            entries.mapIndexed { i, entry ->
                if (i % 4 != 2) {
                    entry
                } else {
                    entry.copy(
                        fileId = DeviceMediaIds.of(entry.fileId),
                        stackMembers = emptyList(),
                        favorite = false,
                        device = when (i) {
                            6 -> DeviceBackup.UPLOADING
                            10 -> DeviceBackup.FAILED
                            else -> DeviceBackup.NOT_BACKED_UP
                        },
                    )
                }
            },
            Grouping.DAY,
            ZoneOffset.UTC,
        ),
    )

    private val synced = SyncStatus(lastSuccess = System.currentTimeMillis() / 1000)

    @Test
    fun grid() = capture(LibraryUiState(items = items, loaded = true, sync = synced))

    /** At nine columns the tiles are too small for the duration; the camera glyph stays (as iOS §17.2). */
    @Test
    fun gridNineColumns() = capture(LibraryUiState(items = items, loaded = true, sync = synced, columns = 9))

    @Test
    fun selection() = capture(LibraryUiState(items = items, loaded = true, selection = setOf(100L, 99L, 98L)))

    @Test
    fun empty() = capture(LibraryUiState(loaded = true, sync = synced))

    @Test
    fun firstSync() =
        capture(LibraryUiState(loaded = true, sync = SyncStatus(running = true, initial = true, indexed = 1200)))

    @Test
    @Config(qualifiers = "+night")
    fun firstSyncDark() = capture(
        LibraryUiState(loaded = true, sync = SyncStatus(running = true, initial = true, indexed = 1200)),
        darkTheme = true,
    )

    @Test
    @Config(qualifiers = "+night")
    fun emptyDark() = capture(LibraryUiState(loaded = true, sync = synced), darkTheme = true)

    @Test
    fun emptyFavorites() = capture(LibraryUiState(loaded = true, sync = synced, filter = TimelineFilter.FAVORITES))

    @Test
    fun emptyVideosCollection() = capture(
        LibraryUiState(loaded = true, sync = synced, filter = TimelineFilter.VIDEOS),
        fixedFilter = TimelineFilter.VIDEOS,
    )

    @Test
    fun offlineFirstSync() =
        capture(LibraryUiState(loaded = true, online = false, sync = failed(NetworkFailure.UNREACHABLE)))

    @Test
    @Config(qualifiers = "+night")
    fun offlineFirstSyncDark() = capture(
        LibraryUiState(loaded = true, online = false, sync = failed(NetworkFailure.UNREACHABLE)),
        darkTheme = true,
    )

    @Test
    fun unreachable() = capture(LibraryUiState(loaded = true, sync = failed(NetworkFailure.UNREACHABLE)))

    @Test
    @Config(qualifiers = "+night")
    fun unreachableDark() =
        capture(LibraryUiState(loaded = true, sync = failed(NetworkFailure.UNREACHABLE)), darkTheme = true)

    @Test
    fun unauthorized() = capture(LibraryUiState(loaded = true, sync = failed(NetworkFailure.UNAUTHORIZED)))

    @Test
    fun maintenance() = capture(LibraryUiState(loaded = true, sync = failed(NetworkFailure.MAINTENANCE)))

    @Test
    fun certificate() = capture(LibraryUiState(loaded = true, sync = failed(NetworkFailure.UNTRUSTED_CERTIFICATE)))

    @Test
    fun gridOffline() = capture(
        LibraryUiState(items = items, loaded = true, online = false, sync = synced.copy(failure = UNREACHABLE)),
    )

    @Test
    @Config(qualifiers = "+night")
    fun gridOfflineDark() = capture(
        LibraryUiState(items = items, loaded = true, online = false, sync = synced.copy(failure = UNREACHABLE)),
        darkTheme = true,
    )

    @Test
    fun gridMaintenance() = capture(
        LibraryUiState(items = items, loaded = true, sync = synced.copy(failure = NetworkFailure.MAINTENANCE)),
    )

    /** Every third photo is available offline (SPEC §6.4, §7.19): the badge left of the favourite heart. */
    @Test
    fun gridAvailableOffline() = capture(LibraryUiState(items = offlineItems, loaded = true, sync = synced))

    @Test
    @Config(qualifiers = "+night")
    fun gridAvailableOfflineDark() =
        capture(LibraryUiState(items = offlineItems, loaded = true, sync = synced), darkTheme = true)

    @Test
    fun gridNotBackedUp() = capture(LibraryUiState(items = deviceItems, loaded = true, sync = synced))

    @Test
    @Config(qualifiers = "+night")
    fun gridNotBackedUpDark() =
        capture(LibraryUiState(items = deviceItems, loaded = true, sync = synced), darkTheme = true)

    @Test
    @Config(fontScale = 2.0f)
    fun gridNotBackedUpLargeFont() = capture(LibraryUiState(items = deviceItems, loaded = true, sync = synced))

    /** A selection with device photos: "Back up now" next to the server's actions. */
    @Test
    fun selectionWithDevicePhotos() = capture(
        LibraryUiState(
            items = deviceItems,
            loaded = true,
            selection = setOf(100L, DeviceMediaIds.of(98L)),
        ),
        selection = SelectionActions(onBackUp = {}),
    )

    /** Ratings and flags (SPEC §7.8): stars and flag top start, rejected photos dimmed. */
    @Test
    fun gridRated() = capture(LibraryUiState(items = items, loaded = true, sync = synced), selection = rated())

    @Test
    @Config(qualifiers = "+night")
    fun gridRatedDark() =
        capture(LibraryUiState(items = items, loaded = true, sync = synced), darkTheme = true, selection = rated())

    /** Below 56 dp the tiles keep the flag and leave out the stars (as iOS). */
    @Test
    fun gridRatedNineColumns() =
        capture(LibraryUiState(items = items, loaded = true, sync = synced, columns = 9), selection = rated())

    /** In selection mode the marks move beside the check. */
    @Test
    fun selectionRated() = capture(
        LibraryUiState(items = items, loaded = true, selection = setOf(100L, 99L)),
        selection = rated(),
    )

    /** The filter menu's "Ratings and flags" (SPEC §7.8, as iOS): the choices, auto-advance and "Delete rejected…". */
    @Test
    fun ratingsFilterMenu() {
        var chosen: CullingFilter? = null
        val ratings = LibraryRatings(CullingFilter.NotRejected, available = true, onFilter = { chosen = it })
        compose.setContent {
            PhotosTheme {
                LibraryScreen(
                    state = LibraryUiState(
                        items = items,
                        loaded = true,
                        sync = synced,
                        culling = CullingFilter.NotRejected,
                    ),
                    images = TileImageLoader.None,
                    onFilter = {},
                    onColumns = {},
                    onRefresh = {},
                    onOpenPhoto = {},
                    ratings = ratings,
                )
            }
        }
        compose.onNodeWithContentDescription("Show, filtered").performClick()
        compose.onNodeWithText("Ratings and flags").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Hide rejected").assertExists()
        compose.onNode(isPopup()).captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Picks").performClick()
        assertEquals(CullingFilter.Picks, chosen)
    }

    /** "Delete rejected…" asks first. */
    @Test
    fun deleteRejectedConfirmation() {
        compose.setContent {
            PhotosTheme {
                LibraryScreen(
                    state = LibraryUiState(
                        items = items,
                        loaded = true,
                        sync = synced,
                        rejected = RejectedPrompt.Confirm(listOf(98L, 96L)),
                    ),
                    images = TileImageLoader.None,
                    onFilter = {},
                    onColumns = {},
                    onRefresh = {},
                    onOpenPhoto = {},
                    ratings = LibraryRatings(CullingFilter.All, available = true),
                )
            }
        }
        compose.onNode(isDialog()).captureRoboImage()
        compose.checkAccessibility()
    }

    private fun rated() = SelectionActions(
        culling = GridCulling(
            state = CullingUiState(
                available = true,
                marks = mapOf(
                    100L to CullingMark(5, CullingFlag.PICK),
                    99L to CullingMark(3),
                    98L to CullingMark(flag = CullingFlag.REJECT),
                    96L to CullingMark(1, CullingFlag.REJECT),
                    95L to CullingMark(flag = CullingFlag.PICK),
                ),
            ),
            onApply = { _, _ -> },
        ),
    )

    @Test
    @Config(qualifiers = "+night")
    fun gridDark() = capture(LibraryUiState(items = items, loaded = true, sync = synced), darkTheme = true)

    private fun failed(failure: NetworkFailure) = SyncStatus(failure = failure)

    private fun capture(
        state: LibraryUiState,
        darkTheme: Boolean = false,
        fixedFilter: TimelineFilter? = null,
        selection: SelectionActions = SelectionActions(),
    ) {
        compose.setContent { Screen(state, darkTheme, fixedFilter, selection) }
        compose.onRoot().captureRoboImage()
        if (state.columns < NINE_COLUMNS) {
            compose.checkAccessibility()
        } else {
            // Nine columns on a phone make tiles of 45 dp: the densest zoom is the user's choice, a pinch undoes it.
            compose.checkAccessibility(accessibilityCheck(TouchTargetSizeCheck::class.java))
        }
    }

    @Composable
    private fun Screen(
        state: LibraryUiState,
        darkTheme: Boolean,
        fixedFilter: TimelineFilter?,
        selection: SelectionActions,
    ) {
        PhotosTheme(darkTheme = darkTheme) {
            LibraryScreen(
                state = state,
                images = TileImageLoader.None,
                onFilter = {},
                onColumns = {},
                onRefresh = {},
                onOpenPhoto = {},
                fixedFilter = fixedFilter,
                onBack = fixedFilter?.let { {} },
                selection = selection,
            )
        }
    }

    private companion object {
        const val NINE_COLUMNS = 9
        val DURATIONS = mapOf(3 to 42_000L, 10 to 3_903_000L)
    }
}
