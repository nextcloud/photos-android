/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.github.takahirom.roborazzi.checkRoboAccessibility
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckPreset
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityHierarchyCheck
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityViewCheckResult
import com.google.android.apps.common.testing.accessibility.framework.checks.TouchTargetSizeCheck
import org.hamcrest.CoreMatchers
import org.hamcrest.Matcher

/**
 * Runs Google's Accessibility Test Framework on what the rule shows (SPEC §6.5): labels, touch targets of 48 dp, text
 * contrast (from the rendered screen, so with Robolectric's native graphics), duplicate labels and more. Fails the test
 * on errors. Compose's own `enableAccessibilityChecks()` does nothing on Robolectric, Roborazzi's checker does.
 *
 * [suppressions] matches results that are known and accepted, with a comment why at the call.
 */
@OptIn(ExperimentalRoborazziApi::class)
fun ComposeContentTestRule.checkAccessibility(
    suppressions: Matcher<in AccessibilityViewCheckResult> = CoreMatchers.not(CoreMatchers.anything()),
) {
    val options = RoborazziATFAccessibilityCheckOptions(
        checker = RoborazziATFAccessibilityChecker(
            preset = AccessibilityCheckPreset.LATEST,
            suppressions = suppressions,
        ),
        failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Error,
    )
    // A dialog or popup is a root of its own, next to the screen.
    val roots = onAllNodes(isRoot())
    repeat(roots.fetchSemanticsNodes().size) { index ->
        roots[index].checkRoboAccessibility(roborazziATFAccessibilityCheckOptions = options)
    }
}

/** Matches every result of [check], for [checkAccessibility]'s suppressions; say at the call why it is accepted. */
fun accessibilityCheck(check: Class<out AccessibilityHierarchyCheck>): Matcher<in AccessibilityViewCheckResult> =
    AccessibilityCheckResultUtils.matchesCheck(check)

/** [checkAccessibility] for Android TV: no touch screen there (D-pad focus), so touch target sizes do not apply. */
fun ComposeContentTestRule.checkTvAccessibility() =
    checkAccessibility(accessibilityCheck(TouchTargetSizeCheck::class.java))
