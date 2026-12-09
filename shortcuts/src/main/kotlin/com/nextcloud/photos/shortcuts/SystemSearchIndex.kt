/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.shortcuts

import android.content.Context
import android.os.Build
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.appsearch.app.AppSearchSession
import androidx.appsearch.app.ExperimentalAppSearchApi
import androidx.appsearch.app.PutDocumentsRequest
import androidx.appsearch.app.SearchSpec
import androidx.appsearch.app.SetSchemaRequest
import androidx.appsearch.builtintypes.PotentialAction
import androidx.appsearch.builtintypes.Thing
import androidx.appsearch.exceptions.AppSearchException
import androidx.appsearch.platformstorage.PlatformStorage
import com.google.common.util.concurrent.ListenableFuture
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AccountId
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.security.MessageDigest
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * One result in the system's search: an album, person or place (SPEC §7.23). [url] is its `nc-photos://` link with
 * the account, which is also its id; [kind] is the result's namespace (`album`, `person`, `place`).
 */
data class SearchItem(val url: String, val kind: String, val name: String, val description: String)

/** The system's search of the device (AppSearch, SPEC §7.23); one database per account. */
interface SystemSearchIndex {
    /** The account's items become [items]. */
    suspend fun replace(account: AccountId, items: List<SearchItem>)

    /** Removes every item of the account (logout, removal, remote wipe, app lock). */
    suspend fun remove(account: AccountId)
}

/**
 * AppSearch's platform storage (Android 12+), which system surfaces such as the launcher's search read; older
 * versions have no system search for apps, and nothing is indexed there. Items are the built-in `Thing` type with a
 * "view" action of the link, as launchers expect, and no image (a cover may be a photo archived since).
 */
@Singleton
class AppSearchIndex @Inject constructor(@param:ApplicationContext private val context: Context) : SystemSearchIndex {
    override suspend fun replace(account: AccountId, items: List<SearchItem>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        session(account) { session ->
            session.setSchemaAsync(
                SetSchemaRequest.Builder()
                    .addDocumentClasses(Thing::class.java)
                    .setDocumentClassDisplayedBySystem(Thing::class.java, true)
                    .setForceOverride(true)
                    .build(),
            ).await()
            session.removeAsync("", SearchSpec.Builder().build()).await()
            if (items.isNotEmpty()) {
                session.putAsync(PutDocumentsRequest.Builder().addDocuments(items.map(::thing)).build()).await()
            }
            session.requestFlushAsync().await()
            PhotosLog.i(TAG, "${items.size} items indexed")
        }
    }

    override suspend fun remove(account: AccountId) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        // An empty schema with force override deletes every type and document of the database.
        session(account) { session ->
            session.setSchemaAsync(SetSchemaRequest.Builder().setForceOverride(true).build()).await()
            session.requestFlushAsync().await()
        }
    }

    @OptIn(ExperimentalAppSearchApi::class) // the built-in types' actions; the type itself is stable
    private fun thing(item: SearchItem): Thing = Thing.Builder(item.kind, item.url)
        .setName(item.name)
        .setDescription(item.description)
        .setUrl(item.url)
        .addPotentialAction(PotentialAction.Builder().setName(VIEW).setUri(item.url).build())
        .setCreationTimestampMillis(System.currentTimeMillis())
        // Replaced by the next pass when it is gone; the time to live only keeps a forgotten item from staying.
        .setDocumentTtlMillis(TTL_MILLIS)
        .build()

    @RequiresApi(Build.VERSION_CODES.S)
    private suspend fun session(account: AccountId, block: suspend (AppSearchSession) -> Unit) {
        try {
            val context = PlatformStorage.SearchContext.Builder(context, databaseName(account)).build()
            PlatformStorage.createSearchSessionAsync(context).await().use { block(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AppSearchException) {
            PhotosLog.w(TAG, "System search not updated", e)
        } catch (e: ExecutionException) {
            PhotosLog.w(TAG, "System search not updated", e)
        } catch (e: IllegalStateException) {
            PhotosLog.w(TAG, "System search not updated", e)
        }
    }

    companion object {
        private const val TAG = "SystemSearch"
        private const val VIEW = "view"
        private const val TTL_DAYS = 60L
        private val TTL_MILLIS = TimeUnit.DAYS.toMillis(TTL_DAYS)

        /** The database of an account: a digest of its id (as iOS's Spotlight domains), so no address is in it. */
        fun databaseName(account: AccountId): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(account.value.toByteArray())
            return "account-" + digest.joinToString("") { "%02x".format(it) }
        }
    }
}

/** The future's value without blocking; its exception as is. */
internal suspend fun <T> ListenableFuture<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addListener({
        try {
            continuation.resume(get())
        } catch (e: ExecutionException) {
            continuation.resumeWithException(e.cause ?: e)
        } catch (e: CancellationException) {
            continuation.cancel(e)
        }
    }, Runnable::run)
    continuation.invokeOnCancellation { cancel(false) }
}
