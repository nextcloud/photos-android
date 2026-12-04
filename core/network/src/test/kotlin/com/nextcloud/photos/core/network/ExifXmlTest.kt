/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExifXmlTest {
    /** Shortened from a stock Nextcloud 33 answer for the skeleton's Frog.jpg. */
    private val xml = """<?xml version="1.0"?>
        <d:multistatus xmlns:d="DAV:" xmlns:nc="http://nextcloud.org/ns"><d:response>
        <d:href>/remote.php/dav/files/admin/Photos/Frog.jpg</d:href><d:propstat><d:prop>
        <nc:metadata-photos-exif><ExposureTime>1/500</ExposureTime><FNumber>28/5</FNumber>
        <ISOSpeedRatings>8000</ISOSpeedRatings><ComponentsConfiguration></ComponentsConfiguration>
        <MakerNote>base64:AAEC</MakerNote><LensModel>EF70-200mm f/2.8L &amp; more</LensModel>
        <SubjectArea><a>1</a></SubjectArea></nc:metadata-photos-exif>
        <nc:metadata-photos-ifd0><Make>Canon</Make><Model>Canon EOS 5D Mark III</Model></nc:metadata-photos-ifd0>
        </d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>"""

    @Test
    fun readsTagsOfBothBlocks() {
        val tags = ExifXml.tags(xml)
        assertEquals("1/500", tags["ExposureTime"])
        assertEquals("8000", tags["ISOSpeedRatings"])
        assertEquals("Canon EOS 5D Mark III", tags["Model"])
        assertEquals("EF70-200mm f/2.8L & more", tags["LensModel"])
        assertFalse("MakerNote" in tags)
        assertFalse("SubjectArea" in tags)
    }

    @Test
    fun missingPropertiesGiveNoTags() {
        val notFound = """<d:multistatus xmlns:d="DAV:" xmlns:nc="http://nextcloud.org/ns"><d:response><d:propstat>
            <d:prop><nc:metadata-photos-exif/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat>
            </d:response></d:multistatus>"""
        assertTrue(ExifXml.tags(notFound).isEmpty())
    }

    /** Nextcloud 33 names the offset tags "UndefinedTag:0x9010" to "…0x9012", which its XML makes all the same. */
    @Test
    fun offsetOfOlderServers() {
        fun exif(vararg offsets: String) = ExifXml.tags(
            "<nc:metadata-photos-exif><DateTimeOriginal>2024:06:14 23:30:00</DateTimeOriginal>" +
                offsets.joinToString("") { "<UndefinedTag__x____>$it</UndefinedTag__x____>" } +
                "</nc:metadata-photos-exif>",
        )["OffsetTimeOriginal"]
        assertEquals("+09:00", exif("+09:00"))
        assertEquals("+09:00", exif("+09:00", "+09:00", "+09:00"))
        // OffsetTime (the last edit), OffsetTimeOriginal, OffsetTimeDigitized
        assertEquals("+09:00", exif("+02:00", "+09:00", "+09:00"))
        // Two that differ: which is which is unknown.
        assertNull(exif("+02:00", "+09:00"))
        assertNull(exif("1234/10"))
        // Photos 7 names it.
        assertEquals(
            "-05:00",
            ExifXml.tags(
                "<nc:metadata-photos-exif><OffsetTimeOriginal>-05:00</OffsetTimeOriginal>" +
                    "<UndefinedTag__x____>+09:00</UndefinedTag__x____></nc:metadata-photos-exif>",
            )["OffsetTimeOriginal"],
        )
    }

    /** A SEARCH answer of a stock Nextcloud 33 for three file ids (shortened). */
    @Test
    fun readsTheFilesOfASearch() {
        val search = """<?xml version="1.0"?>
            <d:multistatus xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns" xmlns:nc="http://nextcloud.org/ns">
            <d:response><d:href>/remote.php/dav/files/admin/Photos/Readme.md</d:href><d:propstat><d:prop>
            <oc:fileid>13</oc:fileid><d:getetag>&quot;1a6e&quot;</d:getetag></d:prop>
            <d:status>HTTP/1.1 200 OK</d:status></d:propstat><d:propstat><d:prop><nc:metadata-photos-exif/></d:prop>
            <d:status>HTTP/1.1 404 Not Found</d:status></d:propstat></d:response>
            <d:response><d:href>/remote.php/dav/files/admin/tz/tokyo.jpg</d:href><d:propstat><d:prop>
            <oc:fileid>12</oc:fileid><d:getetag>&quot;b151&quot;</d:getetag><nc:metadata-photos-exif>
            <DateTimeOriginal>2024:06:14 23:30:00</DateTimeOriginal><UndefinedTag__x____>+09:00</UndefinedTag__x____>
            </nc:metadata-photos-exif></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
            </d:multistatus>"""
        val files = ExifXml.files(search)
        assertEquals(
            listOf(
                FileExif(13, "1a6e", emptyMap()),
                FileExif(
                    12,
                    "b151",
                    mapOf(
                        "DateTimeOriginal" to "2024:06:14 23:30:00",
                        "UndefinedTag__x____" to "+09:00",
                        "OffsetTimeOriginal" to "+09:00",
                    ),
                ),
            ),
            files,
        )
    }
}
