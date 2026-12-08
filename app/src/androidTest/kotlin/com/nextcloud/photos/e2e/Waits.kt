/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.e2e

import android.view.View
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.ViewInteraction
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import org.hamcrest.Description
import org.hamcrest.Matcher
import org.hamcrest.TypeSafeMatcher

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

/** The first view matching [matcher], for lists where several match (the grid's tiles). */
fun first(matcher: Matcher<View>): Matcher<View> = object : TypeSafeMatcher<View>() {
    private var found: View? = null

    override fun describeTo(description: Description) {
        description.appendText("first of ")
        matcher.describeTo(description)
    }

    override fun matchesSafely(view: View): Boolean {
        if (!matcher.matches(view)) return false
        if (found == null) found = view
        return found === view
    }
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

/**
 * Scrolls the screen's lazy list or grid (Collections) to the node [matcher] finds, waiting until the list has it: a
 * lazy list composes only what is on screen, and on the small emulator the album cards are below Favourites, Memories,
 * Places, Photos and Videos. A node that is only composed can't be clicked when it is under the navigation bar.
 */
fun ComposeTestRule.scrollToItem(matcher: SemanticsMatcher, timeoutMillis: Long = 60_000) {
    val end = System.currentTimeMillis() + timeoutMillis
    var last: Throwable? = null
    while (System.currentTimeMillis() < end) {
        try {
            onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(matcher)
            return
        } catch (@Suppress("TooGenericExceptionCaught") e: Throwable) {
            last = e
            Thread.sleep(POLL_MS)
        }
    }
    throw AssertionError("No list item ${matcher.description} within $timeoutMillis ms", last)
}

private const val POLL_MS = 500L
