/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.media

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.AccountId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Content URIs of originals dragged to other apps (SPEC §6.6). */
@RunWith(AndroidJUnit4::class)
class OriginalUrisTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun aUriNamesTheAccountAndTheFile() {
        val account = AccountId("alice@cloud.example.com/sub path")
        val uri = OriginalUris.of(context, account, 42)
        assertEquals("content", uri.scheme)
        assertEquals(context.packageName + ".originals", uri.authority)
        assertEquals(OriginalUris.Ref(account, 42), OriginalUris.parse(context, uri))
    }

    @Test
    fun otherUrisAreNotOurs() {
        assertNull(OriginalUris.parse(context, Uri.parse("content://other.app.originals/a/1")))
        assertNull(OriginalUris.parse(context, Uri.parse("content://${context.packageName}.originals/a/x")))
        assertNull(OriginalUris.parse(context, Uri.parse("content://${context.packageName}.originals/a/1/2")))
        assertNull(OriginalUris.parse(context, Uri.parse("file:///${context.packageName}.originals/a/1")))
    }
}
