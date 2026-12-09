/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.shortcuts

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import com.nextcloud.photos.core.domain.shortcuts.AssistantFeature

/**
 * What the launcher shortcuts and the assistant's App Actions open (SPEC §7.23): the app's launcher activity with an
 * `nc-photos://` link (SPEC §4.6), or with [BACK_UP_NOW].
 */
object ShortcutIntents {
    /** "Back up now": a backup run starts and the backup screen opens. */
    const val BACK_UP_NOW = "com.nextcloud.photos.action.BACK_UP_NOW"

    /**
     * Google Assistant's `actions.intent.OPEN_APP_FEATURE` (gplay `shortcuts.xml`): [EXTRA_FEATURE] holds the
     * feature's name as the user said it.
     */
    const val OPEN_FEATURE = "com.nextcloud.photos.action.OPEN_FEATURE"
    const val EXTRA_FEATURE = "feature"

    /** The launcher activity opening [url]. */
    fun link(context: Context, url: String): Intent =
        launcher(context).setAction(Intent.ACTION_VIEW).setData(url.toUri())

    fun backUpNow(context: Context): Intent = launcher(context).setAction(BACK_UP_NOW)

    /** The names of the features the assistant can open, in the user's language. */
    fun featureNames(context: Context): Map<AssistantFeature, List<String>> = mapOf(
        AssistantFeature.SEARCH to R.string.assistant_feature_search,
        AssistantFeature.ON_THIS_DAY to R.string.assistant_feature_on_this_day,
        AssistantFeature.BACK_UP to R.string.assistant_feature_back_up,
    ).mapValues { (_, names) -> context.getString(names).split(',').map(String::trim).filter(String::isNotEmpty) }

    private fun launcher(context: Context): Intent {
        val component = context.packageManager.getLaunchIntentForPackage(context.packageName)?.component
        return Intent().apply {
            if (component != null) setComponent(component) else setPackage(context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
    }
}
