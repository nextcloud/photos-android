/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.login

import com.nextcloud.android.common.ui.login.model.LoginFlowCredentials
import com.nextcloud.photos.core.data.accounts.SignInService
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.ManagedConfiguration
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.sso.SsoAccount
import com.nextcloud.photos.core.network.sso.SsoAccounts
import com.nextcloud.photos.core.testing.testAccount
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LoginViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val signIn = FakeSignInService()
    private lateinit var viewModel: LoginViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = LoginViewModel(
            signIn,
            mockk<SsoAccounts> { every { isAvailable() } returns false },
            mockk<ManagedConfigurationRepository> { every { current() } returns ManagedConfiguration() },
        )
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun loginFlowSignsInWithoutConfirmation() = runTest(dispatcher) {
        viewModel.onLoginFlowCompleted(LoginFlowCredentials("https://cloud.example.com", "alice", "pw"))
        assertTrue(viewModel.state.value.signingIn)
        advanceUntilIdle()

        assertEquals(listOf(Triple("https://cloud.example.com", "alice", "pw")), signIn.calls)
        assertEquals(signIn.account, viewModel.state.value.signedIn)
    }

    @Test
    fun qrCodeAsksBeforeSendingAnything() = runTest(dispatcher) {
        viewModel.onScanQrCode()
        viewModel.onLoginLink("nc://login/server:https://cloud.example.com&user:alice&password:pw")
        advanceUntilIdle()

        val confirmation = viewModel.state.value.confirmation
        assertEquals("cloud.example.com", confirmation?.serverHost)
        assertEquals(false, viewModel.state.value.scanning)
        assertTrue(signIn.calls.isEmpty())

        viewModel.onConfirm()
        advanceUntilIdle()
        assertEquals(1, signIn.calls.size)
        assertNull(viewModel.state.value.confirmation)
    }

    @Test
    fun dismissedConfirmationSendsNothing() = runTest(dispatcher) {
        viewModel.onLoginLink("nc://login/server:http://cloud.example.com&user:alice&password:pw")
        assertTrue(viewModel.state.value.confirmation!!.isInsecure)
        viewModel.onDismissConfirmation()
        advanceUntilIdle()
        assertTrue(signIn.calls.isEmpty())
    }

    @Test
    fun invalidLinkShowsError() {
        viewModel.onLoginLink("https://example.com")
        assertEquals(SignInError.INVALID_LINK, viewModel.state.value.error)
    }

    @Test
    fun networkFailureBecomesError() = runTest(dispatcher) {
        signIn.failure = NetworkException(NetworkFailure.UNSUPPORTED_VERSION)
        viewModel.onLoginFlowCompleted(LoginFlowCredentials("https://old.example.com", "alice", "pw"))
        advanceUntilIdle()

        assertEquals(SignInError.UNSUPPORTED_VERSION, viewModel.state.value.error)
        assertNull(viewModel.state.value.signedIn)
        viewModel.onDismissError()
        assertNull(viewModel.state.value.error)
    }

    private class FakeSignInService : SignInService {
        val account: Account = testAccount()
        val calls = mutableListOf<Triple<String, String, String>>()
        var failure: Exception? = null

        override suspend fun signInWithFilesApp(account: SsoAccount): Account = account(account.accountName)

        private fun account(name: String) = account.also { calls += Triple(name, "", "") }

        override suspend fun signIn(serverUrl: String, loginName: String, appPassword: String): Account {
            calls += Triple(serverUrl, loginName, appPassword)
            failure?.let { throw it }
            return account
        }
    }
}
