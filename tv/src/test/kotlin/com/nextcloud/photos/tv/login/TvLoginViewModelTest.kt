/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.login

import com.nextcloud.photos.core.data.accounts.SignInService
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.ManagedConfiguration
import com.nextcloud.photos.core.network.LoginFlowSession
import com.nextcloud.photos.core.network.LoginGrant
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.sso.SsoAccount
import com.nextcloud.photos.core.testing.testAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** The TV's login (SPEC §9, as iOS TV-1): address, http:// question, QR code and polling, expiry, errors. */
@OptIn(ExperimentalCoroutinesApi::class)
class TvLoginViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val flow = FakeFlow()
    private val signIns = mutableListOf<Triple<String, String, String>>()
    private var managed = ManagedConfiguration()

    /** A clock that follows the test's virtual time. */
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId?): Clock = this

        override fun instant(): Instant = Instant.ofEpochMilli(dispatcher.scheduler.currentTime)
    }

    private val signIn = object : SignInService {
        override suspend fun signIn(serverUrl: String, loginName: String, appPassword: String): Account {
            signIns += Triple(serverUrl, loginName, appPassword)
            return testAccount(1)
        }

        override suspend fun signInWithFilesApp(account: SsoAccount): Account = error("not on the TV")
    }

    private fun viewModel() = TvLoginViewModel(
        flow,
        signIn,
        clock,
        object : ManagedConfigurationRepository {
            override val configuration: Flow<ManagedConfiguration> = flowOf(managed)

            override fun current() = managed
        },
    )

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun theQrCodeShowsUntilThePhoneGrantsAccess() = scope.runTest {
        val vm = viewModel()
        vm.onAddressChange(" cloud.example.com/ ")
        vm.onContinue()
        runCurrent()
        assertEquals(listOf("https://cloud.example.com"), flow.started)
        assertEquals(TvLoginStep.Waiting(LOGIN_URL, "cloud.example.com"), vm.state.value.step)

        advanceTimeBy(TvLoginViewModel.POLL_MILLIS * 3)
        runCurrent()
        assertTrue(signIns.isEmpty())
        flow.grant = LoginGrant("https://cloud.example.com", "alice", "app-password")
        advanceTimeBy(TvLoginViewModel.POLL_MILLIS)
        runCurrent()
        assertEquals(listOf(Triple("https://cloud.example.com", "alice", "app-password")), signIns)
        assertTrue(vm.state.value.done)
    }

    @Test
    fun cancellingStopsTheFlowSoALateGrantAddsNothing() = scope.runTest {
        val vm = viewModel()
        vm.onAddressChange("cloud.example.com")
        vm.onContinue()
        runCurrent()
        vm.onBack()
        flow.grant = LoginGrant("https://cloud.example.com", "alice", "app-password")
        advanceTimeBy(TvLoginViewModel.POLL_MILLIS * 2)
        runCurrent()
        assertTrue(signIns.isEmpty())
        assertEquals(false, vm.state.value.done)
    }

    @Test
    fun httpAsksFirst() = scope.runTest {
        val vm = viewModel()
        vm.onAddressChange("http://192.168.1.2")
        vm.onContinue()
        assertEquals(TvLoginStep.ConfirmUnencrypted("http://192.168.1.2", "192.168.1.2"), vm.state.value.step)
        assertTrue(flow.started.isEmpty())
        vm.onBack()
        assertEquals(TvLoginStep.Address, vm.state.value.step)
        vm.onContinue()
        vm.onConfirmUnencrypted()
        runCurrent()
        assertEquals(listOf("http://192.168.1.2"), flow.started)
    }

    @Test
    fun anExpiredFlowSaysSo() = scope.runTest {
        val vm = viewModel()
        vm.onAddressChange("cloud.example.com")
        vm.onContinue()
        advanceTimeBy(TvLoginViewModel.FLOW_LIFETIME_MILLIS + TvLoginViewModel.POLL_MILLIS)
        runCurrent()
        assertEquals(TvLoginStep.Address, vm.state.value.step)
        assertEquals(TvLoginError.EXPIRED, vm.state.value.error)
    }

    @Test
    fun anUnreachableServerIsAnError() = scope.runTest {
        flow.startFailure = NetworkFailure.UNREACHABLE
        val vm = viewModel()
        vm.onAddressChange("nowhere.example.com")
        vm.onContinue()
        runCurrent()
        assertEquals(TvLoginStep.Address, vm.state.value.step)
        assertEquals(TvLoginError.UNREACHABLE, vm.state.value.error)
    }

    @Test
    fun aManagedServerIsFilledInAndTheOnlyOne() = scope.runTest {
        managed = ManagedConfiguration(serverUrl = "https://cloud.example.org")
        val vm = viewModel()
        assertEquals("https://cloud.example.org", vm.state.value.address)
        vm.onAddressChange("other.example.com")
        vm.onContinue()
        assertEquals(TvLoginError.NOT_ALLOWED, vm.state.value.error)
        assertTrue(flow.started.isEmpty())
    }

    private class FakeFlow : TvLoginFlow {
        val started = mutableListOf<String>()
        var grant: LoginGrant? = null
        var startFailure: NetworkFailure? = null

        override suspend fun start(serverUrl: String): LoginFlowSession {
            startFailure?.let { throw NetworkException(it) }
            started += serverUrl
            return LoginFlowSession(LOGIN_URL, "$serverUrl/login/v2/poll", "token")
        }

        override suspend fun poll(session: LoginFlowSession): LoginGrant? = grant
    }

    private companion object {
        const val LOGIN_URL = "https://cloud.example.com/login/v2/flow/abc"
    }
}
