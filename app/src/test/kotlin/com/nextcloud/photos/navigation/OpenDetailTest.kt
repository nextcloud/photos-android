/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

/** A detail opened from the list replaces the detail next to it (SPEC §6.1 list-detail). */
class OpenDetailTest {
    private fun isList(route: Route) = route is SettingsRoute

    @Test
    fun replacesTheDetailsAfterTheList() {
        val stack = mutableListOf<Route>(HomeRoute, SettingsRoute, AboutRoute, LicensesRoute)
        stack.openDetail(AccountsRoute, ::isList)
        assertEquals(listOf(HomeRoute, SettingsRoute, AccountsRoute), stack)
    }

    @Test
    fun opensNextToTheList() {
        val stack = mutableListOf<Route>(HomeRoute, SettingsRoute)
        stack.openDetail(ServerInfoRoute, ::isList)
        assertEquals(listOf(HomeRoute, SettingsRoute, ServerInfoRoute), stack)
    }

    @Test
    fun pushesWithoutAList() {
        val stack = mutableListOf<Route>(HomeRoute)
        stack.openDetail(AccountsRoute, ::isList)
        assertEquals(listOf(HomeRoute, AccountsRoute), stack)
    }
}
