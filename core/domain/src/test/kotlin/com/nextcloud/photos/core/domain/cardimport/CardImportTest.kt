/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.cardimport

import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.ServerMediaFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** Card import's rules (SPEC §7.18.9, as iOS `CardImportTests`). */
class CardImportTest {
    private fun item(name: String, folder: String = "DCIM/100CANON", at: Long? = 1_700_000_000, size: Long = 100) =
        CardItem("$folder/$name", name, folder, size, at, CardItem.kindOf(name))

    @Test
    fun onlyMediaFilesAreTaken() {
        assertTrue(CardItem.isMedia("IMG_0001.JPG"))
        assertTrue(CardItem.isMedia("IMG_0001.CR3"))
        assertTrue(CardItem.isMedia("MVI_0002.MP4"))
        assertFalse(CardItem.isMedia("MVI_0002.THM"))
        assertFalse(CardItem.isMedia("IMG_0001.XMP"))
        assertFalse(CardItem.isMedia(".IMG_0001.JPG"))
        assertEquals(MediaKind.VIDEO, CardItem.kindOf("clip.MTS"))
    }

    /** RAW and JPEG of a shot in one folder are one group, newest first; the JPEG leads. */
    @Test
    fun rawAndJpegOfAShotGoTogether() {
        val groups = CardGroup.groups(
            listOf(
                item("IMG_0001.CR3", at = 1_700_000_001),
                item("IMG_0001.JPG", at = 1_700_000_000),
                item("IMG_0002.JPG", at = 1_700_000_100),
                item("IMG_0001.JPG", folder = "DCIM/101CANON", at = 1_600_000_000),
            ),
        )
        assertEquals(3, groups.size)
        assertEquals("IMG_0002.JPG", groups[0].leader.name)
        assertEquals(listOf("IMG_0001.JPG", "IMG_0001.CR3"), groups[1].items.map { it.name })
        assertTrue(groups[1].hasRaw)
        assertEquals(1_700_000_000L, groups[1].capturedAt)
        assertEquals(200L, groups[1].size)
        assertEquals("DCIM/101CANON", groups[2].leader.folder)
    }

    @Test
    fun foldersFollowThePattern() {
        val utc = ZoneId.of("UTC")
        val date = 1_700_000_000L // 2023-11-14 22:13:20 UTC
        assertEquals("/Photos/2023/2023-11-14", DestinationPattern.DEFAULT.folder(date, zone = utc))
        assertEquals(
            "/Photos/2023-11-15",
            DestinationPattern("/Photos/{yyyy-MM-dd}").folder(date, zone = ZoneId.of("Asia/Tokyo")),
        )
        assertEquals("/Photos/23/Nov", DestinationPattern("Photos/{yy}/{MMM}").folder(date, zone = utc))
        assertEquals(
            "/Photos/2023/2023-11-14 EOS R6-II",
            DestinationPattern("/Photos/{yyyy}/{yyyy-MM-dd} {camera}").folder(date, "EOS R6/II", utc),
        )
        assertEquals("/Photos/Camera", DestinationPattern("/Photos/{camera}").folder(date, " ", utc))
        assertEquals("/Photos/Unknown date", DestinationPattern("/Photos/{yyyy}").folder(null, zone = utc))
        // `..`, empty parts and unknown parts.
        assertEquals("/a/b", DestinationPattern("/../a//./b/").folder(date, zone = utc))
        assertEquals("/x/{foo}", DestinationPattern("x/{foo}").folder(date, zone = utc))
        assertTrue(DestinationPattern.DEFAULT.isValid)
        assertFalse(DestinationPattern("/{foo}").isValid)
        assertFalse(DestinationPattern("/").isValid)
        DestinationPattern.SUGGESTIONS.forEach { assertTrue(it, DestinationPattern(it).isValid) }
    }

    @Test
    fun theLedgerKnowsEarlierImports() {
        val one = item("IMG_0001.JPG")
        val ledger = CardImportLedger().recorded(listOf(one), "/Photos/IMG_0001.JPG")
        assertTrue(one in ledger)
        assertFalse(one.copy(size = 101) in ledger)
        assertTrue(one.copy(name = "img_0001.jpg") in ledger)
        assertEquals(ledger, CardImportLedger.decode(ledger.encode()))
        assertEquals(CardImportLedger(), CardImportLedger.decode("not json"))
    }

    @Test
    fun windowsSpanADay() {
        val items = (0 until 5).map { item("IMG_$it.JPG", at = 1_700_000_000L + it * 10 * 3600) } +
            item("NO_DATE.JPG", at = null)
        val windows = CardMatching.windows(items)
        assertEquals(listOf(1, 3, 2), windows.map { it.size })
    }

    @Test
    fun filesOnTheServerAreFound() {
        val card = item("IMG_0001.JPG", size = 5000)
        fun server(name: String, size: Long = 5000, taken: Long? = null, modified: Long? = null) =
            ServerMediaFile(1, "/Photos/$name", "image/jpeg", size, lastModified = modified, originalDateTime = taken)
        assertTrue(CardMatching.isOnServer(card, listOf(server("IMG_0001.JPG"))))
        assertTrue(CardMatching.isOnServer(card, listOf(server("renamed.jpg", taken = 1_700_000_001))))
        assertTrue(CardMatching.isOnServer(card, listOf(server("renamed.jpg", modified = 1_700_000_000))))
        // EXIF local time read as UTC: whole hours off.
        assertTrue(CardMatching.isOnServer(card, listOf(server("renamed.jpg", taken = 1_700_000_000 + 2 * 3600))))
        assertFalse(CardMatching.isOnServer(card, listOf(server("renamed.jpg", taken = 1_700_000_000 + 2 * 3600 + 30))))
        assertFalse(CardMatching.isOnServer(card, listOf(server("IMG_0001.JPG", size = 4999))))
        // A RAW is never the JPEG.
        assertFalse(
            CardMatching.isOnServer(item("IMG_0001.CR3", size = 5000), listOf(server("x.jpg", taken = 1_700_000_000))),
        )
    }
}
