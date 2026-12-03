/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.view.View
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.ViewInteraction
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import org.hamcrest.Matcher

/** Waits until a View matching [matcher] is shown (the grid is a RecyclerView, outside Compose's test tree). */
fun waitForView(matcher: Matcher<View>, timeoutMillis: Long = 60_000): ViewInteraction {
    val end = System.currentTimeMillis() + timeoutMillis
    var last: Throwable? = null
    while (System.currentTimeMillis() < end) {
        try {
            return onView(matcher).check(matches(isDisplayed()))
        } catch (@Suppress("TooGenericExceptionCaught") e: Throwable) {
            last = e
            Thread.sleep(POLL_MS)
        }
    }
    throw AssertionError("View not shown within $timeoutMillis ms", last)
}

/** Polls [condition] (for example the server state) until it holds. */
fun eventually(timeoutMillis: Long = 60_000, condition: () -> Boolean) {
    val end = System.currentTimeMillis() + timeoutMillis
    while (System.currentTimeMillis() < end) {
        if (condition()) return
        Thread.sleep(POLL_MS)
    }
    throw AssertionError("Condition not met within $timeoutMillis ms")
}

private const val POLL_MS = 500L
