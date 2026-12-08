/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The decrypted push subjects of the notifications app's push-v2.md and webpush-v2.md. */
class PushMessagesTest {
    @Test
    fun readsANotification() {
        assertEquals(
            PushMessage.Notification(1337, "photos", "You have memories from 3 years ago", "onthisday", "2026-12-08"),
            PushMessages.parse(
                """{"nid":1337,"app":"photos","subject":"You have memories from 3 years ago",""" +
                    """"type":"onthisday","id":"2026-12-08"}""",
            ),
        )
    }

    @Test
    fun readsDeletes() {
        assertEquals(PushMessage.Delete(listOf(1337)), PushMessages.parse("""{"nid":1337,"delete":true}"""))
        assertEquals(
            PushMessage.Delete(listOf(1, 2, 3)),
            PushMessages.parse("""{"nids":[1,2,3],"delete-multiple":true}"""),
        )
        assertEquals(PushMessage.DeleteAll, PushMessages.parse("""{"delete-all":true}"""))
    }

    @Test
    fun readsTheWebPushActivation() {
        assertEquals(
            PushMessage.Activation("40e28f21-73f3-4de5-bf4a-ab837c6fd4a7"),
            PushMessages.parse("""{"activationToken":"40e28f21-73f3-4de5-bf4a-ab837c6fd4a7"}"""),
        )
    }

    @Test
    fun missingFieldsAreEmptyAndUnknownFieldsIgnored() {
        assertEquals(
            PushMessage.Notification(5, "photos", "", "", ""),
            PushMessages.parse("""{"nid":5,"app":"photos","new":"field"}"""),
        )
    }

    @Test
    fun anythingElseIsNothing() {
        assertNull(PushMessages.parse("not json"))
        assertNull(PushMessages.parse("[]"))
        assertNull(PushMessages.parse("""{"app":"photos"}"""))
        assertNull(PushMessages.parse("""{"nid":"x"}"""))
    }
}
