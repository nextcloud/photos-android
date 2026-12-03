/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
