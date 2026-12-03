/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.security

/** Encrypted bytes plus the initialisation vector needed to decrypt them. */
class SealedSecret(val iv: ByteArray, val ciphertext: ByteArray)

/**
 * Encrypts secrets (app passwords) with a key that never leaves the device (SPEC §4.3).
 * One key per alias, so removing an account destroys exactly its key.
 */
interface SecretCipher {
    fun encrypt(alias: String, plaintext: ByteArray): SealedSecret

    fun decrypt(alias: String, sealed: SealedSecret): ByteArray

    fun deleteKey(alias: String)
}
