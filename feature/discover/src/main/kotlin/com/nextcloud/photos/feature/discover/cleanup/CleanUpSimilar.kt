/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.cleanup

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BurstMode
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.designsystem.StateAction
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.domain.cleanup.BestShot
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.folders.FolderImages
import java.text.NumberFormat

/**
 * Similar shots (SPEC §7.15, as iOS `SimilarShotsScreen`): series of photos taken one after the other that look alike,
 * compared on this device. Each series as cards, the best shot marked with why it was chosen; a tap keeps another
 * shot; "Delete N other shots…" asks first (count, size) and moves them to the trash bin with Undo. Above the list, how
 * far the comparison got, and "Compare now" while it is not complete.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimilarShotsScreen(
    state: CleanUpUiState,
    previews: FolderImages,
    actions: CleanUpActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val messages = remember { SnackbarHostState() }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.cleanup_similar_shots)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
        snackbarHost = { SnackbarHost(messages) },
    ) { padding ->
        val sets = state.similar
        val status = state.similarStatus
        when {
            // Off in Settings › Search: nothing is compared; offer to turn it on (as iOS "Turn On").
            status.off -> StateMessage(
                icon = Icons.Outlined.BurstMode,
                title = stringResource(R.string.cleanup_similar_off),
                modifier = Modifier.padding(padding),
                message = stringResource(R.string.cleanup_similar_off_message),
                action = StateAction(stringResource(R.string.cleanup_similar_turn_on), actions.onTurnOnSimilar),
            )

            sets == null -> Unit

            sets.isEmpty() -> Column(Modifier.fillMaxSize().padding(padding)) {
                SimilarProgressNote(status, actions, Modifier.padding(16.dp))
                StateMessage(
                    icon = Icons.Outlined.CheckCircle,
                    title = stringResource(R.string.cleanup_similar_empty_title),
                    message = if (status.complete) {
                        stringResource(R.string.cleanup_similar_empty_message)
                    } else {
                        stringResource(R.string.cleanup_similar_empty_incomplete, count(status.counts?.compared ?: 0))
                    },
                )
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                item(key = "intro") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            stringResource(R.string.cleanup_similar_intro),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SimilarProgressNote(status, actions)
                    }
                }
                items(sets, key = { it.set.id }) { review -> SimilarSetView(review, previews, actions) }
            }
        }
    }
    DeleteConfirmation(state, actions, messages)
}

/** How far the comparison on this device got: running with progress, or "Compared X of Y" with "Compare now". */
@Composable
private fun SimilarProgressNote(status: SimilarStatus, actions: CleanUpActions, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val running = status.running
    val counts = status.counts
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            running != null -> {
                Text(
                    if (running.total > 0) {
                        stringResource(R.string.cleanup_similar_running, count(running.done), count(running.total))
                    } else {
                        stringResource(R.string.cleanup_similar_running_short)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                if (running.total > 0) {
                    LinearProgressIndicator(
                        progress = { running.done.toFloat() / running.total },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }

            counts != null && !status.complete -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    Icons.Outlined.BurstMode,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(ICON),
                )
                Text(
                    stringResource(R.string.cleanup_similar_progress, count(counts.compared), count(counts.total)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = actions.onCompareNow) {
                    Text(stringResource(R.string.cleanup_similar_compare_now))
                }
            }
        }
        Text(
            stringResource(R.string.cleanup_similar_privacy),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

/** One series: every file of its shots side by side, the kept shot's files marked; a tap keeps another shot. */
@Composable
private fun SimilarSetView(review: SimilarReview, previews: FolderImages, actions: CleanUpActions) {
    val context = LocalContext.current
    val deletable = review.deletable
    val freed = Formatter.formatShortFileSize(context, review.freeableBytes)
    val colors = MaterialTheme.colorScheme
    val shots = review.shots
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            pluralStringResource(R.plurals.cleanup_similar_set_title, shots.size, shots.size, freed),
            style = MaterialTheme.typography.titleMedium,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            shots.forEach { shot ->
                // The shown file first, then its copies.
                val files = listOf(review.shown(shot)) + shot.filter { it != review.shown(shot) }
                items(files, key = { it.fileId }) { item ->
                    CopyCard(item, kept = review.isKept(shot), previews) {
                        actions.onKeepShot(review.set.id, shot.first().fileId)
                    }
                }
            }
        }
        Text(
            "${reason(review)} ${stringResource(R.string.cleanup_similar_keep_hint)}",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        if (deletable.isEmpty()) {
            Text(
                stringResource(R.string.cleanup_similar_no_permission),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        } else {
            OutlinedButton(
                onClick = { actions.onDeleteShots(review.set.id) },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
            ) {
                Text(pluralStringResource(R.plurals.cleanup_delete_shots, deletable.size, deletable.size))
            }
        }
    }
}

/** Why the kept shot is kept, as iOS words it. */
@Composable
private fun reason(review: SimilarReview): String {
    val group = review.set.group
    return when {
        review.userChose -> stringResource(R.string.cleanup_similar_keep_chosen)

        review.shots.firstOrNull { review.isKept(it) }.orEmpty().any { it.favorite } ->
            stringResource(R.string.cleanup_similar_keep_favorite)

        group.analysed == 0 -> stringResource(R.string.cleanup_similar_keep_unanalysed)

        else -> {
            val why = stringResource(R.string.cleanup_similar_keep_best, summary(group.reasons))
            if (group.analysed < group.shots.size) {
                "$why ${stringResource(R.string.cleanup_similar_preliminary)}"
            } else {
                why
            }
        }
    }
}

/** "Sharpest, well exposed"; for no reasons the balance of everything (iOS `BestShotWording.summary`). */
@Composable
private fun summary(reasons: List<BestShot.Reason>): String {
    if (reasons.isEmpty()) return stringResource(R.string.cleanup_best_balance)
    val joined = reasons.map { stringResource(it.phrase) }.joinToString(stringResource(R.string.cleanup_best_separator))
    return joined.replaceFirstChar { it.titlecase() }
}

private val BestShot.Reason.phrase: Int
    get() = when (this) {
        BestShot.Reason.FAVORITE -> R.string.cleanup_best_favorite
        BestShot.Reason.PICKED -> R.string.cleanup_best_picked
        BestShot.Reason.EYES_OPEN -> R.string.cleanup_best_eyes_open
        BestShot.Reason.EVERYONE_IN_FRAME -> R.string.cleanup_best_everyone
        BestShot.Reason.SMILING -> R.string.cleanup_best_smiling
        BestShot.Reason.SHARPEST -> R.string.cleanup_best_sharpest
        BestShot.Reason.LOOKING_AT_CAMERA -> R.string.cleanup_best_looking
        BestShot.Reason.WELL_EXPOSED -> R.string.cleanup_best_well_exposed
        BestShot.Reason.BEST_COMPOSED -> R.string.cleanup_best_composed
    }

private fun count(value: Int): String = NumberFormat.getIntegerInstance().format(value)

private val ICON = 20.dp
