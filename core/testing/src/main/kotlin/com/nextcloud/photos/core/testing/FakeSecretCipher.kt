/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.data.security.SealedSecret
import com.nextcloud.photos.core.data.security.SecretCipher

/** Reversible "encryption" (XOR with the alias) that records which keys exist; the Keystore is not in Robolectric. */
class FakeSecretCipher : SecretCipher {
    val keys = mutableSetOf<String>()

    override fun encrypt(alias: String, plaintext: ByteArray): SealedSecret {
        keys += alias
        return SealedSecret(iv = byteArrayOf(1), ciphertext = xor(alias, plaintext))
    }

    override fun decrypt(alias: String, sealed: SealedSecret): ByteArray {
        check(alias in keys) { "No key for $alias" }
        return xor(alias, sealed.ciphertext)
    }

    override fun deleteKey(alias: String) {
        keys -= alias
    }

    private fun xor(alias: String, bytes: ByteArray): ByteArray {
        val key = alias.toByteArray()
        return ByteArray(bytes.size) { (bytes[it].toInt() xor key[it % key.size].toInt()).toByte() }
    }
}
