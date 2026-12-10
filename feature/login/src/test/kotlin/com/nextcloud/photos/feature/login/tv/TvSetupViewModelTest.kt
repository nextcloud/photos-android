/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.login.tv

import com.nextcloud.photos.core.domain.tv.TvLoginLink
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.testAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** Signing in a TV from the phone (SPEC §9): only a login page of an account's server is opened. */
@OptIn(ExperimentalCoroutinesApi::class)
class TvSetupViewModelTest {
    private val alice = testAccount(1)
    private val bob = testAccount(2, server = "https://other.example.com")
    private val page = "https://other.example.com/index.php/login/v2/flow/abc"

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun theTvIsSignedInWithTheAccountOfItsServer() = runTest {
        val vm = TvSetupViewModel(FakeAccountRepository(listOf(alice, bob)))
        vm.onScanned(TvLoginLink.qrText(page, "Living room TV"))
        assertEquals(TvSetupStep.Confirm(TvLoginLink(page, "Living room TV"), bob), vm.state.value.step)
        vm.onConfirm()
        assertEquals(TvSetupStep.Opened, vm.state.value.step)
        assertEquals("$page?user=user2", vm.state.value.open)
        vm.onOpened()
        assertNull(vm.state.value.open)
    }

    @Test
    fun aServerWithoutAccountOrAnotherCodeOpensNothing() = runTest {
        val vm = TvSetupViewModel(FakeAccountRepository(listOf(alice)))
        vm.onScanned(page)
        assertEquals(TvSetupStep.NotOurs(serverOfTv = true), vm.state.value.step)
        vm.onConfirm()
        assertNull(vm.state.value.open)
        vm.onScanAgain()
        vm.onScanned("https://example.com/somewhere")
        assertEquals(TvSetupStep.NotOurs(serverOfTv = false), vm.state.value.step)
    }
}
