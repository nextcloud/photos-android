/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.nextcloud.photos.core.domain.push.PushCrypto
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AccountId
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The device's RSA key pair for push through the push proxy, one per account (as iOS): the server encrypts each
 * push with the public key, only this device can read it.
 */
interface PushKeys {
    /** The account's public key; made on first use. */
    fun publicKey(account: AccountId): PublicKey

    /** Decrypts a push subject with the account's private key; null when there is no key or it does not fit. */
    fun decrypt(account: AccountId, data: ByteArray): ByteArray?

    fun delete(account: AccountId)
}

/** [PushKeys] in the Android Keystore (SPEC §7.21): the private key never leaves it. */
@Singleton
class KeystorePushKeys @Inject constructor() : PushKeys {

    private val keyStore: KeyStore by lazy { KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) } }

    @Synchronized
    override fun publicKey(account: AccountId): PublicKey {
        keyStore.getCertificate(alias(account))?.publicKey?.let { return it }
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, ANDROID_KEYSTORE)
        generator.initialize(
            KeyGenParameterSpec.Builder(alias(account), KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(PushCrypto.KEY_SIZE)
                .setEncryptionPaddings(
                    KeyProperties.ENCRYPTION_PADDING_RSA_OAEP,
                    KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1,
                )
                .setDigests(KeyProperties.DIGEST_SHA1, KeyProperties.DIGEST_SHA256)
                .build(),
        )
        return generator.generateKeyPair().public
    }

    override fun decrypt(account: AccountId, data: ByteArray): ByteArray? = try {
        (keyStore.getKey(alias(account), null) as? PrivateKey)?.let { PushCrypto.decrypt(it, data) }
    } catch (e: GeneralSecurityException) {
        PhotosLog.w(TAG, "Could not decrypt a push", e)
        null
    }

    override fun delete(account: AccountId) {
        try {
            keyStore.deleteEntry(alias(account))
        } catch (e: GeneralSecurityException) {
            PhotosLog.w(TAG, "Could not delete the push key", e)
        }
    }

    private fun alias(account: AccountId) = "push-${account.value}"

    private companion object {
        const val TAG = "PushKeys"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
