/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import java.security.cert.X509Certificate

/** Why a server call failed, in terms the UI can explain (SPEC §6.3). */
enum class NetworkFailure {
    /** No network, DNS failure, connection refused or timed out. */
    UNREACHABLE,

    /** The server's certificate is not trusted; the user can choose to trust it (SPEC §5.1). */
    UNTRUSTED_CERTIFICATE,

    /** Credentials were rejected (revoked app password, deleted user). */
    UNAUTHORIZED,

    /** The server is in maintenance mode. */
    MAINTENANCE,

    /** Not a Nextcloud server, or one that is not installed. */
    NOT_NEXTCLOUD,

    /** Older than the minimum supported Nextcloud version. */
    UNSUPPORTED_VERSION,

    /** The installed Files app cannot forward the requests Photos needs (single sign-on). */
    FILES_APP_TOO_OLD,

    /** The organisation allows only another server (managed configuration). */
    SERVER_NOT_ALLOWED,

    /** Anything else, including unexpected responses. */
    OTHER,
}

/**
 * Thrown by the core/network wrappers instead of exposing android-library result types.
 *
 * @param certificate the server certificate for [NetworkFailure.UNTRUSTED_CERTIFICATE]
 */
class NetworkException(
    val failure: NetworkFailure,
    message: String? = null,
    cause: Throwable? = null,
    val certificate: X509Certificate? = null,
    /** HTTP status of the answer, when there was one (for example 412 for a changed file). */
    val httpStatus: Int? = null,
) : Exception(message ?: failure.name, cause)
