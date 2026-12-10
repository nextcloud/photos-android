/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import android.content.res.Resources
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.OutlinedFlag
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.model.CullingCommand
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.CullingMark
import com.nextcloud.photos.core.model.CullingTags
import kotlinx.coroutines.delay

/** The yellow of picks and stars (as iOS `.yellow`). */
val CullingYellow = Color(0xFFFFC107)

/** "Pick", "Reject", "Unflag" (SPEC §7.8, as iOS `CullingWording.flagTitle`). */
fun cullingFlagTitle(flag: CullingFlag): Int = when (flag) {
    CullingFlag.PICK -> R.string.culling_pick
    CullingFlag.REJECT -> R.string.culling_reject
    CullingFlag.NONE -> R.string.culling_unflag
}

fun cullingFlagIcon(flag: CullingFlag): ImageVector = when (flag) {
    CullingFlag.PICK -> Icons.Filled.Flag
    CullingFlag.REJECT -> Icons.Outlined.Cancel
    CullingFlag.NONE -> Icons.Outlined.OutlinedFlag
}

/** "3 stars", "No rating". */
fun cullingRatingTitle(resources: Resources, stars: Int): String = if (stars == 0) {
    resources.getString(R.string.culling_no_rating)
} else {
    resources.getQuantityString(R.plurals.culling_stars, stars, stars)
}

/** A search chip of photos rated at least [stars]: "★★★ or more", "★★★★★" (as iOS `SearchFilter.rating` label). */
fun ratingChipLabel(resources: Resources, stars: Int): String {
    val name = CullingTags.ratingName(stars)
    return if (stars >= CullingTags.MAX_RATING) name else resources.getString(R.string.culling_rating_or_more, name)
}

/** For TalkBack and the tiles: "3 stars, Picked"; "Not rated" for none (as iOS `CullingWording.description`). */
fun cullingDescription(resources: Resources, mark: CullingMark): String {
    val parts = buildList {
        if (mark.rating > 0) add(cullingRatingTitle(resources, mark.rating))
        when (mark.flag) {
            CullingFlag.PICK -> add(resources.getString(R.string.culling_picked))
            CullingFlag.REJECT -> add(resources.getString(R.string.culling_rejected))
            CullingFlag.NONE -> Unit
        }
    }
    return if (parts.isEmpty()) resources.getString(R.string.culling_not_rated) else parts.joinToString(", ")
}

/** The label of a rating or flag key in the system's shortcut list. */
fun cullingKeyLabel(resources: Resources, command: CullingCommand): String = when (command) {
    is CullingCommand.Flag -> resources.getString(cullingFlagTitle(command.flag))
    is CullingCommand.Rate -> cullingRatingTitle(resources, command.stars)
}

/** The shortcut list entry of the rating and flag keys (Meta+/). */
fun cullingShortcuts(resources: Resources): ShortcutGroup =
    CullingKeys.MAP.group(resources.getString(R.string.culling_keys_title)) { cullingKeyLabel(resources, it) }

/** The submenus of the Flag and Rating entries of a menu. */
enum class CullingSubmenu { FLAG, RATING }

/** "Flag ›" and "Rating ›" in a menu; [onOpen] shows the submenu in the menu's place (as iOS's submenus). */
@Composable
fun CullingMenuEntries(onOpen: (CullingSubmenu) -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(R.string.culling_flag)) },
        leadingIcon = { Icon(Icons.Outlined.Flag, contentDescription = null) },
        trailingIcon = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        onClick = { onOpen(CullingSubmenu.FLAG) },
    )
    DropdownMenuItem(
        text = { Text(stringResource(R.string.culling_rating)) },
        leadingIcon = { Icon(Icons.Outlined.StarOutline, contentDescription = null) },
        trailingIcon = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        onClick = { onOpen(CullingSubmenu.RATING) },
    )
}

/**
 * The items of a Flag or Rating submenu: Pick, Reject, Unflag; 5 stars … No rating (as iOS `CullingMenu`), with a
 * back row. [mark] (one photo) checks the current one; [autoAdvance] adds its switch to the ratings.
 */
@Composable
fun CullingSubmenuItems(
    submenu: CullingSubmenu,
    mark: CullingMark?,
    onBack: () -> Unit,
    onCommand: (CullingCommand) -> Unit,
    autoAdvance: Boolean? = null,
    onAutoAdvance: (Boolean) -> Unit = {},
) {
    val resources = LocalResources.current
    DropdownMenuItem(
        text = {
            Text(stringResource(if (submenu == CullingSubmenu.FLAG) R.string.culling_flag else R.string.culling_rating))
        },
        leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.culling_back)) },
        onClick = onBack,
    )
    HorizontalDivider()
    when (submenu) {
        CullingSubmenu.FLAG -> listOf(CullingFlag.PICK, CullingFlag.REJECT, CullingFlag.NONE).forEach { flag ->
            DropdownMenuItem(
                text = { Text(stringResource(cullingFlagTitle(flag))) },
                leadingIcon = { Icon(cullingFlagIcon(flag), contentDescription = null) },
                trailingIcon = { if (mark?.flag == flag) Icon(Icons.Filled.Check, contentDescription = null) },
                onClick = { onCommand(CullingCommand.Flag(flag)) },
            )
        }

        CullingSubmenu.RATING -> {
            for (stars in CullingTags.MAX_RATING downTo 0) {
                DropdownMenuItem(
                    text = { Text(cullingRatingTitle(resources, stars)) },
                    leadingIcon = {
                        Icon(
                            if (stars ==
                                0
                            ) {
                                Icons.Outlined.StarOutline
                            } else {
                                Icons.Filled.Star
                            },
                            contentDescription = null,
                        )
                    },
                    trailingIcon = { if (mark?.rating == stars) Icon(Icons.Filled.Check, contentDescription = null) },
                    onClick = { onCommand(CullingCommand.Rate(stars)) },
                )
            }
            if (autoAdvance != null) {
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.culling_auto_advance)) },
                    trailingIcon = { Checkbox(checked = autoAdvance, onCheckedChange = null) },
                    onClick = { onAutoAdvance(!autoAdvance) },
                )
            }
        }
    }
}

/** The stars and flag of the photo shown, in a corner of the viewer (as iOS `CullingMarkPill`). */
@Composable
fun CullingMarkPill(mark: CullingMark, modifier: Modifier = Modifier) {
    if (mark.isEmpty) return
    val description = cullingDescription(LocalResources.current, mark)
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = PILL_ALPHA),
        contentColor = Color.White,
        modifier = modifier.clearAndSetSemantics { contentDescription = description },
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (mark.flag != CullingFlag.NONE) {
                Icon(
                    cullingFlagIcon(mark.flag),
                    contentDescription = null,
                    tint = if (mark.flag == CullingFlag.PICK) CullingYellow else LocalContentColor.current,
                    modifier = Modifier.size(PILL_ICON_DP.dp),
                )
            }
            if (mark.rating > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    repeat(mark.rating) {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = null,
                            tint = CullingYellow,
                            modifier = Modifier.size(PILL_ICON_DP.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * "★★★" or a flag, large, in the middle for a moment after a key or menu command (as iOS `CullingFeedbackView`):
 * the command was understood. Put it over the grid or the photo, filling it.
 */
@Composable
fun CullingFeedbackOverlay(feedback: CullingFeedback?, onDone: (Long) -> Unit, modifier: Modifier = Modifier) {
    CullingAnnouncement(feedback)
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(feedback?.id) {
        val id = feedback?.id ?: return@LaunchedEffect
        delay(FEEDBACK_MS)
        done(id)
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            feedback != null,
            enter = fadeIn() + scaleIn(initialScale = FEEDBACK_SCALE),
            exit = fadeOut(),
        ) {
            feedback?.let { FeedbackCard(it) }
        }
    }
}

@Composable
private fun FeedbackCard(feedback: CullingFeedback) {
    val resources = LocalResources.current
    Surface(
        shape = RoundedCornerShape(FEEDBACK_CORNER_DP.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = FEEDBACK_ALPHA),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 3.dp,
        modifier = Modifier.clearAndSetSemantics {},
    ) {
        Column(
            Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (val command = feedback.command) {
                is CullingCommand.Flag -> {
                    Icon(
                        cullingFlagIcon(command.flag),
                        contentDescription = null,
                        tint = if (command.flag == CullingFlag.PICK) CullingYellow else LocalContentColor.current,
                        modifier = Modifier.size(FEEDBACK_FLAG_DP.dp),
                    )
                    Text(stringResource(cullingFlagTitle(command.flag)), style = MaterialTheme.typography.titleMedium)
                }

                is CullingCommand.Rate -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (index in 1..CullingTags.MAX_RATING) {
                            val filled = index <= command.stars
                            Icon(
                                if (filled) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                contentDescription = null,
                                tint = if (filled) CullingYellow else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(FEEDBACK_STAR_DP.dp),
                            )
                        }
                    }
                    Text(cullingRatingTitle(resources, command.stars), style = MaterialTheme.typography.titleMedium)
                }
            }
            if (feedback.count > 1) {
                Text(
                    pluralStringResource(R.plurals.culling_items, feedback.count, feedback.count),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Tells TalkBack what the command did ("3 stars, Picked"), as iOS's announcement. */
@Composable
fun CullingAnnouncement(feedback: CullingFeedback?) {
    val view = androidx.compose.ui.platform.LocalView.current
    val resources = LocalResources.current
    LaunchedEffect(feedback?.id) {
        val mark = feedback?.mark ?: return@LaunchedEffect
        @Suppress("DEPRECATION") // the replacement (accessibility pane titles) does not fit a passing confirmation
        view.announceForAccessibility(cullingDescription(resources, mark))
    }
}

/** "Couldn't rate" and why (as iOS's alert). */
@Composable
fun CullingProblemDialog(problem: CullingProblem?, onDismiss: () -> Unit) {
    problem ?: return
    val message = when (problem) {
        CullingProblem.Unavailable -> stringResource(R.string.culling_unavailable)

        CullingProblem.NeedsConnection -> stringResource(R.string.culling_needs_connection)

        is CullingProblem.CannotCreateTags ->
            stringResource(R.string.culling_cannot_create, problem.names.joinToString(", "))

        CullingProblem.Failed -> stringResource(R.string.culling_failed)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.culling_problem_title)) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.culling_ok)) } },
    )
}

/** Long enough to be read, short enough not to be in the way of the next key (as iOS). */
private const val FEEDBACK_MS = 700L
private const val FEEDBACK_SCALE = 0.85f
private const val FEEDBACK_ALPHA = 0.94f
private const val FEEDBACK_CORNER_DP = 18
private const val FEEDBACK_FLAG_DP = 34
private const val FEEDBACK_STAR_DP = 24
private const val PILL_ICON_DP = 14
private const val PILL_ALPHA = 0.55f
