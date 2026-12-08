/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.people

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/**
 * People of the Recognize app (SPEC §7.9) against a real Nextcloud with Recognize and the faces of
 * scripts/recognize-faces.sh (`RECOGNIZE=1 scripts/test-server.sh`): the API key from the Photos page, the list with
 * face covers, a person's photos with their paths, create, rename, move a face and back, delete; nothing of the seeded
 * faces changes. Skipped unless
 * -Pphotos.testServer=<url> is given and the server has Recognize with those faces (CI's server has no Recognize).
 */
@RunWith(AndroidJUnit4::class)
class PeopleServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val stamp = System.nanoTime()
    private lateinit var service: LibraryPeopleService
    private lateinit var credentials: ClientCredentials

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        service = LibraryPeopleService(
            NextcloudClientFactory(context, SsoAccounts(context)),
            CertificateTrust(context),
            Clock.systemUTC(),
        )
        credentials = ClientCredentials.Basic(serverUrl!!, "admin", "admin", "admin")
        val people = runBlocking { runCatching { service.people(credentials) } }
        assumeTrue("The server has no Recognize", people.isSuccess)
        assumeTrue(
            "No faces from scripts/recognize-faces.sh",
            people.getOrThrow().any { it.name == ANNA },
        )
    }

    @Test
    fun listsPeopleWithFaceCoversMostPhotosFirst() = runTest {
        val people = service.people(credentials)

        val anna = people.single { it.name == ANNA }
        assertEquals(2, anna.count)
        assertTrue(anna.coverFileId != null && anna.coverBox != null)
        assertTrue(people.all { it.id != null })
    }

    @Test
    fun readsAPersonsPhotosWithTheirPaths() = runTest {
        val faces = service.faces(credentials, ANNA)

        assertEquals(
            setOf("/Photos/Nextcloud community.jpg", "/Photos/Library.jpg"),
            faces.map { it.photo.path }.toSet(),
        )
        assertTrue(faces.all { it.childName.startsWith("${it.detectionId}-") && it.box != null })
        assertEquals("Gorilla.jpg", service.faces(credentials, null).single().photo.name)
    }

    @Test
    fun createsRenamesAndDeletesAPerson() = runTest {
        val name = "Dana $stamp"
        val renamed = "Erik $stamp"
        service.create(credentials, name)
        try {
            service.rename(credentials, name, renamed)
            // A name another person has is refused.
            val taken = assertThrows(NetworkException::class.java) {
                runBlocking { service.rename(credentials, renamed, ANNA) }
            }
            assertEquals(PRECONDITION_FAILED, taken.httpStatus)
            // A person without faces is not listed, but has a (empty) list of photos.
            assertTrue(service.faces(credentials, renamed).isEmpty())
        } finally {
            service.delete(credentials, renamed)
        }
        assertEquals(
            NOT_FOUND,
            assertThrows(NetworkException::class.java) {
                runBlocking { service.faces(credentials, renamed) }
            }.httpStatus,
        )
    }

    @Test
    fun movesAFaceToANewPersonAndBack() = runTest {
        val name = "Carla $stamp"
        val face = service.faces(credentials, ANNA).first()
        service.create(credentials, name)
        try {
            service.moveFace(credentials, face.childName, ANNA, name)
            assertEquals(listOf(face.detectionId), service.faces(credentials, name).map { it.detectionId })
            service.moveFace(credentials, face.childName, name, ANNA)
        } finally {
            service.delete(credentials, name)
        }
        assertEquals(2, service.faces(credentials, ANNA).size)
        // A person that does not exist any more counts as deleted.
        service.delete(credentials, name)
    }

    private companion object {
        const val ANNA = "Anna"
        const val NOT_FOUND = 404
        const val PRECONDITION_FAILED = 412
    }
}
