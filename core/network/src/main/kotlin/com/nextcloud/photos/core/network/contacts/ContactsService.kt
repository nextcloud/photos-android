/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.contacts

import com.nextcloud.android.lib.resources.contacts.GetContactBirthdaysRemoteOperation
import com.nextcloud.photos.core.model.ContactBirthday
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.toNetworkException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import com.nextcloud.android.lib.resources.contacts.ContactBirthday as LibraryBirthday

/**
 * The birthdays in the user's Nextcloud Contacts (SPEC §7.9, as iOS `contactBirthdays`, §22.3): read-only over
 * CardDAV. Failures (no address books, refused) come as a `NetworkException`.
 */
fun interface ContactsService {
    suspend fun birthdays(credentials: ClientCredentials): List<ContactBirthday>
}

/** [ContactsService] with android-library's `GetContactBirthdaysRemoteOperation`, also for SSO accounts. */
@Singleton
class LibraryContactsService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : ContactsService {
    override suspend fun birthdays(credentials: ClientCredentials): List<ContactBirthday> = certificates.retrying {
        withContext(Dispatchers.IO) {
            @Suppress("DEPRECATION")
            val client = clients.nextcloudClient(credentials)
            val result = GetContactBirthdaysRemoteOperation().execute(client)
            if (!result.isSuccess) throw result.toNetworkException()
            result.resultData.orEmpty().map { it.toModel() }
        }
    }

    private fun LibraryBirthday.toModel() = ContactBirthday(uid, name, givenName, nicknames, month, day, year)
}
