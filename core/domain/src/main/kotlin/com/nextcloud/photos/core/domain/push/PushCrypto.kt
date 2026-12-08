/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.push

import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.ProviderException
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher

/**
 * The cryptography of push through the Nextcloud push proxy (the notifications app's `docs/push-v2.md`, as the Files
 * app and iOS §7.21): the device's RSA key pair encrypts, the user's server key signs.
 */
object PushCrypto {
    /** RSA-2048, as the notifications app expects (it checks the PEM's length). */
    const val KEY_SIZE = 2048

    /** The proxy's default padding is PKCS#1 v1.5; servers set to `push_encryption_padding` OAEP use OAEP SHA-1. */
    const val OAEP = "RSA/ECB/OAEPWithSHA-1AndMGF1Padding"
    const val PKCS1 = "RSA/ECB/PKCS1Padding"

    private const val SIGNATURE = "SHA512withRSA"
    private const val PEM_LINE = 64
    private const val BEGIN = "-----BEGIN PUBLIC KEY-----"
    private const val END = "-----END PUBLIC KEY-----"

    /** `pushTokenHash`: SHA-512 of the push token, lower-case hex. */
    fun pushTokenHash(token: String): String =
        MessageDigest.getInstance("SHA-512").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }

    /** `devicePublicKey`: the key as PEM with 64-character lines and a final line break (451 characters). */
    fun publicKeyPem(key: PublicKey): String {
        val base64 = Base64.getEncoder().encodeToString(key.encoded)
        return "$BEGIN\n" + base64.chunked(PEM_LINE).joinToString("\n") + "\n$END\n"
    }

    /** A PEM public key, as the server answers with its `publicKey`. */
    fun publicKey(pem: String): PublicKey {
        val base64 = pem.replace(BEGIN, "").replace(END, "").filterNot(Char::isWhitespace)
        return KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(base64)))
    }

    /** True when [signature] is the user's server key's SHA-512 RSA signature of [data]. False for a broken key. */
    fun verify(serverPublicKeyPem: String, data: ByteArray, signature: ByteArray): Boolean = try {
        Signature.getInstance(SIGNATURE).run {
            initVerify(publicKey(serverPublicKeyPem))
            update(data)
            verify(signature)
        }
    } catch (_: GeneralSecurityException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }

    /**
     * Decrypts a push subject with the device's [privateKey]: OAEP, else PKCS#1 v1.5 (as the Files app and iOS).
     * [cipher] makes the cipher for a transformation (the Android Keystore's for a key that lives there).
     */
    fun decrypt(privateKey: PrivateKey, data: ByteArray, cipher: (String) -> Cipher = Cipher::getInstance): ByteArray =
        try {
            cipher(OAEP).run {
                init(Cipher.DECRYPT_MODE, privateKey)
                doFinal(data)
            }
        } catch (_: GeneralSecurityException) {
            // BadPaddingException for PKCS#1 data; the Android Keystore may wrap it in other exceptions.
            pkcs1(privateKey, data, cipher)
        } catch (_: ProviderException) {
            pkcs1(privateKey, data, cipher)
        }

    private fun pkcs1(privateKey: PrivateKey, data: ByteArray, cipher: (String) -> Cipher): ByteArray =
        cipher(PKCS1).run {
            init(Cipher.DECRYPT_MODE, privateKey)
            doFinal(data)
        }
}
