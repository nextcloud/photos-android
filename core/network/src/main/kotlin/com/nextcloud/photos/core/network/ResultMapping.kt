/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import com.owncloud.android.lib.common.network.CertificateCombinedException
import com.owncloud.android.lib.common.operations.RemoteOperationResult
import com.owncloud.android.lib.common.operations.RemoteOperationResult.ResultCode
import java.security.cert.X509Certificate

internal fun ResultCode.toFailure(): NetworkFailure = when (this) {
    ResultCode.UNAUTHORIZED -> NetworkFailure.UNAUTHORIZED

    ResultCode.SSL_RECOVERABLE_PEER_UNVERIFIED -> NetworkFailure.UNTRUSTED_CERTIFICATE

    ResultCode.MAINTENANCE_MODE -> NetworkFailure.MAINTENANCE

    ResultCode.INSTANCE_NOT_CONFIGURED, ResultCode.BAD_OC_VERSION -> NetworkFailure.NOT_NEXTCLOUD

    ResultCode.HOST_NOT_AVAILABLE,
    ResultCode.WRONG_CONNECTION,
    ResultCode.TIMEOUT,
    ResultCode.NO_NETWORK_CONNECTION,
    ResultCode.SSL_ERROR,
    -> NetworkFailure.UNREACHABLE

    else -> NetworkFailure.OTHER
}

/** The result data, or a [NetworkException] describing the failure. */
internal fun <T : Any> RemoteOperationResult<T>.dataOrThrow(): T {
    if (!isSuccess) throw toNetworkException()
    return resultData ?: throw NetworkException(NetworkFailure.OTHER, "Empty result")
}

internal fun RemoteOperationResult<*>.toNetworkException(): NetworkException = NetworkException(
    failure = code.toFailure(),
    message = "$code (HTTP $httpCode)",
    cause = exception,
    certificate = untrustedCertificate(exception),
    httpStatus = httpCode.takeIf { it > 0 },
)

/** The server certificate the user may choose to trust, from android-library's certificate exception. */
internal fun untrustedCertificate(error: Throwable?): X509Certificate? = generateSequence(error) {
    it.cause
}.filterIsInstance<CertificateCombinedException>().firstOrNull()?.serverCertificate
