/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.libraryimport

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Reading ZIP parts in place (as iOS `ZipReaderTests`). */
class ZipReaderTest {
    private val fixture = ImportFixture()
    private val zip = File(fixture.root.parentFile, "${fixture.root.name}.zip")

    @After
    fun tearDown() {
        fixture.remove()
        zip.delete()
    }

    private fun content(): ByteArray {
        // Compressible and random-ish content, larger than one read chunk.
        val big = ByteArray(600_000)
        for (index in 0 until 300_000) {
            big[2 * index] = (index % 251).toByte()
            big[2 * index + 1] = ((index * 7) % 13).toByte()
        }
        return big
    }

    private fun readsEntries(stored: Boolean) {
        val big = content()
        fixture.write("a/big.bin", big)
        fixture.write("a/b/small.txt", "hello zip")
        fixture.write("a/b/ünïcode name.jpg", fixture.bytes(9, 10))
        fixture.zip(zip, stored = stored)

        ZipReader(FileSource(zip)).use { reader ->
            val files = reader.entries.filter { !it.isDirectory }
            val bigEntry = files.first { it.path.endsWith("big.bin") }
            assertEquals(big.size.toLong(), bigEntry.size)
            assertEquals(if (stored) ZipReader.STORED else ZipReader.DEFLATED, bigEntry.method)
            val target = File(fixture.root, "out.bin")
            reader.extract(bigEntry, target)
            assertArrayEquals(big, target.readBytes())
            val small = files.first { it.path.endsWith("small.txt") }
            assertEquals("hello zip", reader.data(small).decodeToString())
            assertTrue(files.any { it.path.endsWith("ünïcode name.jpg") })
            // A resumed upload skips what the server has.
            reader.open(bigEntry).use { stream ->
                stream.skip(500_000)
                assertArrayEquals(big.copyOfRange(500_000, big.size), stream.readBytes())
            }
        }
    }

    @Test
    fun readsDeflatedEntries() = readsEntries(stored = false)

    @Test
    fun readsStoredEntries() = readsEntries(stored = true)

    @Test
    fun detectsDamagedData() {
        fixture.write("x.txt", fixture.bytes(65, 5000))
        fixture.zip(zip, stored = true, folder = fixture.root)
        val entry = ZipReader(FileSource(zip)).use { reader -> reader.entries.first { it.path.endsWith("x.txt") } }
        val bytes = zip.readBytes()
        // Flip one byte of the stored content (after the local header, its name and its extra fields).
        val header = entry.localHeaderOffset.toInt()
        val skip = bytes.u16(header + 26) + bytes.u16(header + 28)
        bytes[header + 30 + skip + 100] = (bytes[header + 30 + skip + 100].toInt() xor 0xFF).toByte()
        zip.writeBytes(bytes)
        ZipReader(FileSource(zip)).use { reader ->
            val error = assertThrows(ZipException::class.java) { reader.data(entry) }
            assertEquals(ZipException.Reason.CHECKSUM_MISMATCH, error.reason)
        }
        val notZip = assertThrows(ZipException::class.java) { ZipReader(FileSource(File(fixture.root, "x.txt"))) }
        assertEquals(ZipException.Reason.NOT_A_ZIP, notZip.reason)
    }
}
