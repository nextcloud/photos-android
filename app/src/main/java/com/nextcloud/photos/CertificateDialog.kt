/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.network.CertificateDetails
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** "Trust this certificate?" with subject, issuer, validity and the SHA-256 fingerprint (SPEC §5.1). */
@Composable
fun CertificateDialog(details: CertificateDetails, onAnswer: (Boolean) -> Unit) {
    val dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault())
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        title = { Text(stringResource(R.string.certificate_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.certificate_message))
                Text(
                    stringResource(R.string.certificate_subject, details.subject),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(R.string.certificate_issuer, details.issuer),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(
                        R.string.certificate_validity,
                        dates.format(details.validFrom),
                        dates.format(details.validUntil),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(R.string.certificate_fingerprint, details.sha256),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onAnswer(true) }) { Text(stringResource(R.string.certificate_trust)) }
        },
        dismissButton = {
            TextButton(onClick = { onAnswer(false) }) { Text(stringResource(R.string.certificate_cancel)) }
        },
    )
}

@ThemePreviews
@Composable
private fun CertificateDialogPreview() {
    PhotosTheme {
        CertificateDialog(
            CertificateDetails(
                subject = "CN=cloud.example.com",
                issuer = "CN=Example private CA",
                validFrom = Instant.parse("2026-01-01T00:00:00Z"),
                validUntil = Instant.parse("2027-01-01T00:00:00Z"),
                sha256 = List(32) { "AB" }.joinToString(":"),
            ),
            onAnswer = {},
        )
    }
}
