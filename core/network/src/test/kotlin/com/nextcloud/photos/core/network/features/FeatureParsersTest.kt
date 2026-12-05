/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.features

import com.nextcloud.photos.core.model.PhotosConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixtures recorded by photos-apple from stock Photos (master, 8.0.0) and an extended server. */
class FeatureParsersTest {
    private fun fixture(server: String, name: String): String =
        checkNotNull(javaClass.classLoader?.getResource("fixtures/$server/$name")).readText()

    @Test
    fun stockInitialState() {
        val page = fixture("stock-master", "photos-page.html")
        val config = InitialStateParser.toConfig(InitialStateParser.parse(page))
        assertEquals(listOf("/Photos"), config.sourceFolders)
        assertEquals("/Photos", config.uploadFolder)
        assertTrue("image/heic" in config.imageMimes)
        assertFalse(config.croppedLayout)
    }

    @Test
    fun extendedInitialState() {
        val page = fixture("extended", "photos-page.html")
        val config = InitialStateParser.toConfig(InitialStateParser.parse(page))
        assertTrue(config.systemTagsEnabled)
        assertFalse(config.recognizeEnabled)
        assertTrue("video/x-matroska" in config.videoMimes)
        assertEquals(emptyList<String>(), config.nomediaPaths)
    }

    @Test
    fun brokenPageFallsBackToDefaults() {
        val state = InitialStateParser.parse("""<input id="initial-state-photos-photosSourceFolders" value="%%%">""")
        assertEquals(PhotosConfig(), InitialStateParser.toConfig(state))
    }

    @Test
    fun configApiMissingOnStockServers() {
        // Stock servers answer 998 "Invalid query": no companion config API.
        assertNull(FeatureParsers.ocsData(fixture("stock-master", "config.json")))
    }

    @Test
    fun searchProviders() {
        val extended = FeatureParsers.ocsData(fixture("extended", "search-providers.json"))
        val stock = FeatureParsers.ocsData(fixture("stock-master", "search-providers.json"))
        assertTrue(FeatureParsers.hasSearchProvider(extended, "photos_albums"))
        assertFalse(FeatureParsers.hasSearchProvider(stock, "photos_albums"))
    }

    @Test
    fun taskTypes() {
        val stock = FeatureParsers.ocsData(fixture("stock-master", "tasktypes.json"))
        assertEquals(emptySet<String>(), FeatureParsers.taskTypes(stock))
        val withTypes = FeatureParsers.ocsData(
            """{"ocs":{"meta":{"statuscode":200},"data":{"types":{"core:text2text":{},"core:image2text:ocr":{}}}}}""",
        )
        assertEquals(setOf("core:text2text", "core:image2text:ocr"), FeatureParsers.taskTypes(withTypes))
    }

    /** android-library keeps the `files.forbidden_filename*` capabilities as JSON arrays (SPEC §7.18.2). */
    @Test
    fun forbiddenFilenameLists() {
        assertEquals(listOf("<", ">", "\\", "/"), FeatureParsers.stringList("""["<", ">", "\\", "/"]"""))
        assertEquals(emptyList<String>(), FeatureParsers.stringList(null))
        assertEquals(emptyList<String>(), FeatureParsers.stringList(""))
        assertEquals(emptyList<String>(), FeatureParsers.stringList("not json"))
        assertEquals(emptyList<String>(), FeatureParsers.stringList("""{"a":1}"""))
    }
}
