/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.sso

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.google.gson.Gson
import com.nextcloud.android.sso.AccountImporter
import com.nextcloud.android.sso.aidl.NextcloudRequest
import com.nextcloud.android.sso.api.NextcloudAPI
import com.nextcloud.android.sso.exceptions.NextcloudUnsupportedMethodException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** A Files app account the user chose for single sign-on. */
data class SsoAccount(val accountName: String, val userId: String, val serverUrl: String)

/**
 * Android-SingleSignOn integration (SPEC §5.1): whether the Files app is installed, picking one of its accounts, and
 * one NextcloudAPI binding per account. The picker runs through Activity results, which MainActivity forwards to
 * [onActivityResult].
 */
@Singleton
class SsoAccounts @Inject constructor(@param:ApplicationContext private val context: Context) {

    private val apis = ConcurrentHashMap<String, NextcloudAPI>()
    private var pending: CompletableDeferred<SsoAccount?>? = null

    /** True when a Files app that offers single sign-on is installed. */
    fun isAvailable(): Boolean = FILES_PACKAGES.any { packageName ->
        runCatching { context.packageManager.getPackageInfo(packageName, 0) }.isSuccess
    }

    /** Opens the installed Files app, for example to turn its auto upload off (SPEC §7.18.2); null without it. */
    fun filesAppLaunchIntent(): Intent? = FILES_PACKAGES.firstNotNullOfOrNull { packageName ->
        runCatching { context.packageManager.getLaunchIntentForPackage(packageName) }.getOrNull()
    }

    /** Lets the user choose a Files account and grant access; null when cancelled. */
    suspend fun pick(activity: Activity): SsoAccount? {
        val deferred = CompletableDeferred<SsoAccount?>()
        pending?.complete(null)
        pending = deferred
        runCatching { AccountImporter.pickNewAccount(activity) }.onFailure { deferred.complete(null) }
        return deferred.await()
    }

    /** Forwarded from the Activity; returns true when the result belonged to the SSO flow. */
    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?, activity: Activity): Boolean {
        if (requestCode != AccountImporter.CHOOSE_ACCOUNT_SSO &&
            requestCode != AccountImporter.REQUEST_AUTH_TOKEN_SSO
        ) {
            return false
        }
        val result = runCatching {
            AccountImporter.onActivityResult(requestCode, resultCode, data, activity) { account ->
                pending?.complete(SsoAccount(account.name, account.userId, account.url.trimEnd('/')))
                pending = null
            }
        }
        if (result.isFailure || resultCode != Activity.RESULT_OK) {
            pending?.complete(null)
            pending = null
        }
        return true
    }

    /** The bound API of a Files account; binding is expensive, so it is kept for the app's lifetime. */
    fun api(accountName: String): NextcloudAPI = apis.getOrPut(accountName) {
        NextcloudAPI(context, AccountImporter.getSingleSignOnAccount(context, accountName), Gson())
    }

    /**
     * Whether the installed Files app forwards SEARCH, needed for the timeline (and with it PROPPATCH, REPORT and COPY,
     * added in the same Files release). Older versions refuse the method before sending anything.
     */
    suspend fun supportsPhotos(accountName: String): Boolean = withContext(Dispatchers.IO) {
        val request = NextcloudRequest.Builder()
            .setMethod("SEARCH")
            .setUrl("/remote.php/dav/")
            .setHeader(mapOf("Content-Type" to listOf("text/xml")))
            .setRequestBody(PROBE_SEARCH)
            .build()
        try {
            api(accountName).performNetworkRequestV2(request).body.close()
            true
        } catch (_: NextcloudUnsupportedMethodException) {
            false
        } catch (@Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception) {
            // Any other answer means the Files app forwarded the request.
            true
        }
    }

    private companion object {
        val FILES_PACKAGES = listOf("com.nextcloud.client", "com.nextcloud.android.beta", "com.nextcloud.android.qa")
        const val PROBE_SEARCH = """<?xml version="1.0"?><d:searchrequest xmlns:d="DAV:"><d:basicsearch>""" +
            """<d:select><d:prop><d:getlastmodified/></d:prop></d:select><d:from><d:scope><d:href>/files/</d:href>""" +
            """<d:depth>0</d:depth></d:scope></d:from><d:where><d:eq><d:prop><d:getcontenttype/></d:prop>""" +
            """<d:literal>none/none</d:literal></d:eq></d:where><d:limit><d:nresults>1</d:nresults></d:limit>""" +
            """</d:basicsearch></d:searchrequest>"""
    }
}
