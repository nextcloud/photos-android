/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.push

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher

/** The push proxy's cryptography (SPEC §7.21) against a push recorded from Nextcloud 33 and generated keys. */
class PushCryptoTest {
    private val fixture = Json.parseToJsonElement(
        javaClass.getResource("/push/push_nc33.json")!!.readText(),
    ) as JsonObject

    private fun field(name: String) = fixture.getValue(name).jsonPrimitive.content

    private val devicePrivateKey: PrivateKey = KeyFactory.getInstance("RSA")
        .generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(field("devicePrivateKey"))))

    @Test
    fun decryptsAndVerifiesWhatTheServerPushed() {
        val subject = Base64.getDecoder().decode(field("subject"))
        val signature = Base64.getDecoder().decode(field("signature"))

        assertTrue(PushCrypto.verify(field("serverPublicKey"), subject, signature))
        val text = PushCrypto.decrypt(devicePrivateKey, subject).decodeToString()
        assertEquals(field("decrypted"), text)
        assertEquals(
            PushMessage.Notification(17, "admin_notifications", "Hello push", "admin_notifications", "6b17a848"),
            PushMessages.parse(text),
        )
    }

    @Test
    fun anotherServersSignatureDoesNotVerify() {
        val subject = Base64.getDecoder().decode(field("subject"))
        val signature = Base64.getDecoder().decode(field("signature"))
        val other = PushCrypto.publicKeyPem(KeyPairGenerator.getInstance("RSA").generateKeyPair().public)

        assertFalse(PushCrypto.verify(other, subject, signature))
        assertFalse(PushCrypto.verify(field("serverPublicKey"), subject + 1, signature))
        assertFalse(PushCrypto.verify("not a key", subject, signature))
    }

    @Test
    fun decryptsOaepToo() {
        // Servers with push_encryption_padding = OAEP.
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(PushCrypto.KEY_SIZE) }.generateKeyPair()
        val message = """{"nid":3,"app":"photos","subject":"You have memories","type":"onthisday","id":"2026-12-08"}"""
        val encrypted = Cipher.getInstance(PushCrypto.OAEP).run {
            init(Cipher.ENCRYPT_MODE, keys.public)
            doFinal(message.toByteArray())
        }

        assertEquals(message, PushCrypto.decrypt(keys.private, encrypted).decodeToString())
    }

    @Test
    fun publicKeyPemIsWhatTheServerAccepts() {
        // The notifications app takes a 2048-bit key in PEM of exactly 450 or 451 characters, 64 per line.
        val key = KeyPairGenerator.getInstance("RSA").apply { initialize(PushCrypto.KEY_SIZE) }.generateKeyPair()

        val pem = PushCrypto.publicKeyPem(key.public)

        assertEquals(451, pem.length)
        assertTrue(pem.startsWith("-----BEGIN PUBLIC KEY-----\n"))
        assertEquals(425, pem.indexOf("\n-----END PUBLIC KEY-----"))
        val body = pem.lines().filter { !it.startsWith("-----") && it.isNotEmpty() }
        assertTrue(body.dropLast(1).all { it.length == 64 })
        assertArrayEquals(key.public.encoded, PushCrypto.publicKey(pem).encoded)
        // The fixture's key was made by openssl and accepted by the server: same format.
        assertEquals(field("devicePublicKey"), PushCrypto.publicKeyPem(PushCrypto.publicKey(field("devicePublicKey"))))
    }

    @Test
    fun pushTokenHashIsLowerCaseSha512Hex() {
        val hash = PushCrypto.pushTokenHash("faketoken")

        assertEquals(128, hash.length)
        assertEquals(hash.lowercase(), hash)
        assertEquals(
            "90eca411fbeba22f2a1e8ade105f54ac849302b21eec540546a69fe132c8bd66" +
                "52c6e73f0e857a2bc9962db55c5d30da668697aeeb1367abec019b0e307fadde",
            hash,
        )
    }
}
