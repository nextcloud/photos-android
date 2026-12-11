/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.extras

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.domain.extras.PostcardContent
import com.nextcloud.photos.core.domain.extras.PostcardFiles
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.network.LinkShareService
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.SharedFileService
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/** A postcard that was sent: the folder with its two sides and the public link (null where links are not allowed). */
data class SentPostcard(val folder: String, val link: String?)

/** The texts a sent postcard needs in the user's language. */
data class PostcardNames(val fallbackFolder: String, val front: String, val back: String, val linkLabel: String)

/**
 * Sends a postcard (SPEC §8, as iOS §16.7.1 `PostcardSender`): the two sides go into a folder of their own below
 * `/Postcards` (which holds a `.nomedia` file, so cards stay out of the timeline), and that folder gets an ordinary
 * read-only public link whose note is the message. Nothing on the server is new.
 */
class PostcardSender @Inject constructor(
    private val credentials: AccountCredentialsProvider,
    private val files: SharedFileService,
    private val links: LinkShareService,
) {
    @Suppress("LongParameterList")
    suspend fun send(
        account: Account,
        front: ByteArray,
        back: ByteArray,
        content: PostcardContent,
        names: PostcardNames,
    ): SentPostcard {
        val auth = credentials.credentials(account)
        val marker = PostcardFiles.ROOT_FOLDER + "/.nomedia"
        if (files.read(auth, marker) == null) {
            try {
                files.write(auth, marker, ByteArray(0), null)
            } catch (e: NetworkException) {
                // Made meanwhile by another device: that is fine.
                PhotosLog.i(TAG, "No .nomedia written: ${e.message}")
            }
        }
        val folder = (1..MAX_ATTEMPTS).asSequence()
            .map {
                PostcardFiles.ROOT_FOLDER + "/" +
                    PostcardFiles.folderName(content.date, content.place, names.fallbackFolder, it)
            }
            .firstOrNull { files.list(auth, it) == null } ?: error("No free folder name")
        try {
            files.write(auth, "$folder/${names.front}", front, null)
            files.write(auth, "$folder/${names.back}", back, null)
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            // No half card is left behind.
            runCatching { files.delete(auth, folder, null) }
            throw e
        }
        val message = PostcardContent.printedMessage(content.message)
        val link = try {
            links.createPublicLink(auth, folder, message.ifEmpty { null }, names.linkLabel)
        } catch (e: NetworkException) {
            // No public links on this server (or for this user): the card goes out as pictures only.
            PhotosLog.i(TAG, "No link for the postcard: ${e.message}")
            null
        }
        return SentPostcard(folder, link)
    }

    private companion object {
        const val TAG = "Postcard"
        const val MAX_ATTEMPTS = 50
    }
}
