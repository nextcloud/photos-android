/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import com.owncloud.android.lib.common.operations.RemoteOperationResult
import com.owncloud.android.lib.common.operations.RemoteOperationResult.ResultCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ResultMappingTest {
    @Test
    fun mapsResultCodes() {
        assertEquals(NetworkFailure.UNAUTHORIZED, ResultCode.UNAUTHORIZED.toFailure())
        assertEquals(NetworkFailure.UNTRUSTED_CERTIFICATE, ResultCode.SSL_RECOVERABLE_PEER_UNVERIFIED.toFailure())
        assertEquals(NetworkFailure.MAINTENANCE, ResultCode.MAINTENANCE_MODE.toFailure())
        assertEquals(NetworkFailure.NOT_NEXTCLOUD, ResultCode.INSTANCE_NOT_CONFIGURED.toFailure())
        assertEquals(NetworkFailure.UNREACHABLE, ResultCode.HOST_NOT_AVAILABLE.toFailure())
        assertEquals(NetworkFailure.UNREACHABLE, ResultCode.TIMEOUT.toFailure())
        assertEquals(NetworkFailure.OTHER, ResultCode.UNKNOWN_ERROR.toFailure())
    }

    @Test
    fun failedResultThrows() {
        val result = RemoteOperationResult<String>(ResultCode.UNAUTHORIZED)
        val exception = assertThrows(NetworkException::class.java) { result.dataOrThrow() }
        assertEquals(NetworkFailure.UNAUTHORIZED, exception.failure)
    }

    @Test
    fun successfulResultReturnsData() {
        val result = RemoteOperationResult<String>(ResultCode.OK).apply { resultData = "data" }
        assertEquals("data", result.dataOrThrow())
    }
}
