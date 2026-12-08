/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.MainActivity
import com.nextcloud.photos.feature.discover.places.MAP_TAG
import com.nextcloud.photos.feature.discover.places.MapViewport
import com.nextcloud.photos.feature.discover.places.PhotoMapSurface
import com.nextcloud.photos.feature.discover.places.PhotoMapTesting
import org.hamcrest.Matchers.startsWith
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Places end to end (SPEC §7.8 MP-1, MP-2): scripts/test-server.sh uploads geotagged photos of Lisbon and Porto and
 * lets the server name their places. Collections › Places shows the map with markers (on a plain surface showing the
 * whole world instead of MapLibre, which loads no tiles in CI) and, switched to Grid, the server's places; a place opens
 * its photos.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PlacesTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Before
    fun setUp() {
        PhotoMapTesting.surface = WORLD
    }

    @After
    fun tearDown() {
        PhotoMapTesting.surface = null
    }

    private fun signedIn(): ActivityScenario<MainActivity> {
        val scenario = ActivityScenario.launch<MainActivity>(
            Intent(Intent.ACTION_VIEW, TestServer.loginLink(TestServer.url))
                .setClass(ApplicationProvider.getApplicationContext(), MainActivity::class.java),
        )
        compose.waitUntilAtLeastOneExists(hasText("Log in?"), TIMEOUT)
        compose.onNode(hasText("Log in") and hasAnyAncestor(isDialog())).performClick()
        compose.skipBackupOffer()
        return scenario
    }

    @Test
    fun mapShowsMarkersAndPlacesOpenTheirPhotos() {
        signedIn().use {
            compose.waitUntilAtLeastOneExists(hasText("Collections"), TIMEOUT)
            compose.onNode(hasText("Collections")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Places"), TIMEOUT)
            compose.onNode(hasText("Places")).performClick()

            // The map, with markers of the geotagged photos once the library is indexed.
            compose.waitUntilAtLeastOneExists(hasTestTag(MAP_TAG), TIMEOUT)
            compose.waitUntilAtLeastOneExists(hasContentDescription(" photo", substring = true), TIMEOUT)

            // The server's places as a grid; a place opens its photos.
            compose.onNode(hasText("Grid")).performClick()
            compose.waitUntilAtLeastOneExists(hasText("Lisbon"), TIMEOUT)
            compose.onNode(hasText("Lisbon")).performClick()
            waitForView(first(withContentDescription(startsWith("Photo, "))))
        }
    }

    private companion object {
        const val TIMEOUT = 60_000L

        /** The whole world at zoom 2, markers listed in a column. */
        val WORLD = PhotoMapSurface { modifier, _, clusters, _, onViewport, marker ->
            LaunchedEffect(Unit) { onViewport(MapViewport(-180.0, -85.0, 180.0, 85.0, zoom = 2.0)) }
            Column(modifier) { clusters.forEach { marker(it, Modifier) } }
        }
    }
}
