/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.FilenameRules
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Files app's test vectors for `AutoRename` (nextcloud/android `AutoRenameTests`), for every extension order. */
class AutoRenameTest {
    private val characters = listOf("<", ">", ":", "\\", "/", "|", "?", "*", "&")
    private val extensionOrders = listOf(
        listOf(" ", ".", ".part", ".part"),
        listOf(".", ".part", ".part", " "),
        listOf(".", ".part", " ", ".part"),
        listOf(".part", " ", ".part", "."),
        listOf(" ", ".", ".PART", ".PART"),
        listOf(".", ".PART", ".PART", " "),
        listOf(".", ".PART", " ", ".PART"),
        listOf(".PART", " ", ".PART", "."),
    )

    private fun rules(extensions: List<String>) =
        FilenameRules(forbiddenCharacters = characters, forbiddenExtensions = extensions, windowsCompatible = true)

    /** Every case holds for every order in which the server lists the forbidden extensions. */
    private fun check(input: String, expected: String, isFolderPath: Boolean? = null, version: Int = 30) {
        for (extensions in extensionOrders) {
            assertEquals(
                "$input with $extensions",
                expected,
                AutoRename.rename(input, rules(extensions), version, isFolderPath),
            )
        }
    }

    @Test
    fun testInvalidChar() = check("file>file.txt", "file_file.txt")

    @Test
    fun testInvalidExtension() = check("file.", "file_")

    @Test
    fun testMultipleInvalidChars() = check("file|name?<>.txt", "file_name___.txt")

    @Test
    fun testStartEndInvalidExtensions() = check(" .file.part ", "_file_part")

    @Test
    fun testStartInvalidExtension() = check(" .file.part", "_file_part")

    @Test
    fun testEndInvalidExtension() = check(".file.part ", "_file_part")

    @Test
    fun testMiddleNonPrintableChar() = check("file\u0001name.txt", "filename.txt")

    @Test
    fun testStartNonPrintableChar() = check("\u0001filename.txt", "filename.txt")

    @Test
    fun testEndNonPrintableChar() = check("filename.txt\u0001", "filename.txt")

    @Test
    fun testExtensionNonPrintableChar() = check("filename.t\u0001xt", "filename.txt")

    @Test
    fun testMiddleInvalidFolderChar() = check("abc/def/kg>/lmo/pp/", "abc/def/kg_/lmo/pp/")

    @Test
    fun testEndInvalidFolderChar() = check("abc/def/kg/lmo/pp>/", "abc/def/kg/lmo/pp_/")

    @Test
    fun testStartInvalidFolderChar() = check(">abc/def/kg/lmo/pp/", "_abc/def/kg/lmo/pp/")

    @Test
    fun testMixedInvalidChar() = check(" file\u0001na>me.txt ", "filena_me.txt")

    @Test
    fun testStartsWithPathSeparator() = check("/abc/def/kg/lmo/pp>/file.txt/", "/abc/def/kg/lmo/pp_/file.txt/")

    @Test
    fun testStartsWithPathSeparatorAndValidFilepath() = check("/COm02/2569.webp/", "/COm02/2569.webp/")

    @Test
    fun testValidFilename() = check(".file.TXT", "_file.txt")

    @Test
    fun testRenameExtensionForFolder() =
        check("/Pictures/@User/SubDir/08.16.07 Ka Yel/", "/Pictures/@User/SubDir/08.16.07 Ka Yel/")

    @Test
    fun testRenameExtensionForFile() =
        check("/Pictures/@User/SubDir/08.16.07 Ka Yel.TXT", "/Pictures/@User/SubDir/08.16.07 Ka Yel.txt")

    @Test
    fun testE2EEFile() = check("a:a.jpg", "a_a.jpg")

    @Test
    fun testRemovingLeadingWhitespace() = check(" readme.txt", "readme.txt")

    @Test
    fun testRemovingTrailingWhitespace() = check("readme.txt ", "readme.txt")

    @Test
    fun testRemovingTrailingAndLeadingWhitespace() = check("   readme.txt  ", "readme.txt")

    @Test
    fun testFolderNameLowercase() = check("Foo.Bar.Baz", "Foo.Bar.Baz", isFolderPath = true)

    @Test
    fun testWCFDisabledOnNextcloud32ShouldSkipRestrictions() {
        val rules = rules(extensionOrders.first()).copy(windowsCompatible = false)
        assertEquals("   readme.txt  ", AutoRename.rename("   readme.txt  ", rules, 32, isFolderPath = true))
    }

    @Test
    fun testWCFEnabledOnNextcloud32ShouldApplyRestrictions() =
        check("   readme.txt  ", "readme.txt", isFolderPath = true, version = 32)

    @Test
    fun testWCFDisabledOnNextcloud30to31ShouldStillApplyRestrictions() {
        val rules = rules(extensionOrders.first()).copy(windowsCompatible = false)
        assertEquals("readme.txt", AutoRename.rename("   readme.txt  ", rules, 30, isFolderPath = true))
    }

    @Test
    fun testWCFOnNextcloudBelow30ShouldSkipRestrictions() {
        assertEquals("   readme.txt  ", AutoRename.rename("   readme.txt  ", rules(extensionOrders.first()), 29, true))
    }

    @Test
    fun testRenameWithLowercasedFiles() {
        check("1.txt", "1.txt")
        check("/1.txt", "/1.txt")
        check("/A/1.txt", "/A/1.txt")
        check("/A/BB/", "/A/BB/")
    }

    @Test
    fun unknownServerVersionKeepsThePath() {
        assertEquals("a:b.JPG", AutoRename.rename("a:b.JPG", rules(extensionOrders.first()), null))
    }
}
