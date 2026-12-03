/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import android.content.Context
import com.owncloud.android.lib.common.network.NetworkUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** What the "Trust this certificate?" dialog shows (SPEC §5.1). */
data class CertificateDetails(
    val subject: String,
    val issuer: String,
    val validFrom: Instant,
    val validUntil: Instant,
    /** SHA-256 of the encoded certificate, as "AB:CD:…". */
    val sha256: String,
) {
    companion object {
        fun of(certificate: X509Certificate) = CertificateDetails(
            subject = certificate.subjectX500Principal.name,
            issuer = certificate.issuerX500Principal.name,
            validFrom = certificate.notBefore.toInstant(),
            validUntil = certificate.notAfter.toInstant(),
            sha256 = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
                .joinToString(":") { "%02X".format(it) },
        )
    }
}

/**
 * Asks the user whether to trust a server certificate that the system does not trust (self-signed, private CA), and
 * stores it in android-library's known-servers store, as the Files app does. One question at a time; the UI shows
 * [pending] and calls [answer].
 */
@Singleton
class CertificateTrust @Inject constructor(@param:ApplicationContext private val context: Context) {

    private val _pending = MutableStateFlow<CertificateDetails?>(null)
    val pending: StateFlow<CertificateDetails?> = _pending.asStateFlow()

    private var answer: CompletableDeferred<Boolean>? = null
    private val oneAtATime = Mutex()

    /** Shows the question and waits; true when the user trusted the certificate, which is then stored. */
    suspend fun ask(certificate: X509Certificate): Boolean = oneAtATime.withLock {
        if (NetworkUtils.isCertInKnownServersStore(certificate, context)) return@withLock true
        val deferred = CompletableDeferred<Boolean>()
        answer = deferred
        _pending.value = CertificateDetails.of(certificate)
        val trusted = try {
            deferred.await()
        } finally {
            _pending.value = null
            answer = null
        }
        if (trusted) NetworkUtils.addCertToKnownServersStore(certificate, context)
        trusted
    }

    fun answer(trust: Boolean) {
        answer?.complete(trust)
    }

    /** Runs [block]; on an untrusted certificate, asks once and retries after the user trusted it. */
    suspend fun <T> retrying(block: suspend () -> T): T = try {
        block()
    } catch (e: NetworkException) {
        val certificate = e.certificate
        if (e.failure != NetworkFailure.UNTRUSTED_CERTIFICATE || certificate == null || !ask(certificate)) throw e
        block()
    }
}
