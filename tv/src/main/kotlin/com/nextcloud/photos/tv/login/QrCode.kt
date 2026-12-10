/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.login

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.net.URLEncoder

/** A QR code of a link as a bitmap: dark modules on white, one pixel per module and a quiet zone. */
object QrCode {
    private const val QUIET_ZONE = 2
    private const val NAME = "tv="

    /**
     * The QR code's text for a login page: the page, and the TV's name in the fragment
     * (`#tv=Living%20room%20TV`), which the phone app reads and the server never sees.
     */
    fun loginText(loginUrl: String, deviceName: String?): String = if (deviceName.isNullOrBlank()) {
        loginUrl
    } else {
        "$loginUrl#$NAME${URLEncoder.encode(deviceName, Charsets.UTF_8.name()).replace("+", "%20")}"
    }

    fun bitmap(text: String): Bitmap {
        val matrix = QRCodeWriter().encode(
            text,
            BarcodeFormat.QR_CODE,
            0,
            0,
            mapOf(EncodeHintType.MARGIN to QUIET_ZONE, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
        )
        val pixels = IntArray(matrix.width * matrix.height) { index ->
            if (matrix[index % matrix.width, index / matrix.width]) Color.BLACK else Color.WHITE
        }
        return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    }
}
