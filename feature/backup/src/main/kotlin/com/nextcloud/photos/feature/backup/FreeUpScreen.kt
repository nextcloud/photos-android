/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.backup.DeviceMediaRemover
import com.nextcloud.photos.core.model.FreeUpCandidate
import com.nextcloud.photos.core.model.FreeUpKeepPeriod
import com.nextcloud.photos.core.model.FreeUpKeepReason
import com.nextcloud.photos.core.model.FreeUpProgress

/** "Free up space on this phone" (SPEC §7.18.8), from the backup screen and Settings › Storage. */
@Composable
fun FreeUpRoute(
    thumbnail: DeviceThumbnail,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FreeUpViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var reviewing by rememberSaveable { mutableStateOf(false) }
    // The system is asked once per request, also after the screen was recreated.
    var asked by rememberSaveable { mutableIntStateOf(0) }
    val remove = rememberDeviceRemoval(viewModel.remover, viewModel::removalFinished)
    LaunchedEffect(state.removalRequest, state.phase) {
        if (state.phase == FreeUpPhase.REMOVING && state.removalRequest > asked) {
            asked = state.removalRequest
            remove(state.removal.map(DeviceMediaRemover::uri))
        }
    }
    val request = rememberMediaPermissionRequest { viewModel.check() }
    val actions = FreeUpActions(
        onBack = onBack,
        onCheck = viewModel::check,
        onKeepRecent = { viewModel.setOptions(state.options.copy(keepRecent = it)) },
        onKeepFavorites = { viewModel.setOptions(state.options.copy(keepFavorites = it)) },
        onReview = { reviewing = true },
        onToggle = viewModel::toggle,
        onSelectAll = viewModel::selectAll,
        onDeselectAll = viewModel::deselectAll,
        onFreeUp = viewModel::freeUp,
        onRequestPermission = request,
    )
    if (reviewing && state.phase == FreeUpPhase.READY) {
        BackHandler { reviewing = false }
        FreeUpReviewScreen(state, thumbnail, actions.copy(onBack = { reviewing = false }), modifier)
    } else {
        FreeUpScreen(state, thumbnail, actions, modifier)
    }
}

@Composable
fun FreeUpScreen(
    state: FreeUpState,
    thumbnail: DeviceThumbnail,
    actions: FreeUpActions,
    modifier: Modifier = Modifier,
) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    var periods by rememberSaveable { mutableStateOf(false) }
    BackupPage(title = stringResource(R.string.free_up_title), onBack = actions.onBack, modifier = modifier) {
        when (state.phase) {
            FreeUpPhase.LOADING -> Unit

            FreeUpPhase.UNAVAILABLE -> item(key = "unavailable") { Unavailable(state, actions) }

            FreeUpPhase.CHECKING, FreeUpPhase.RECHECKING -> item(key = "progress") { Progress(state.progress) }

            FreeUpPhase.REMOVING -> item(key = "progress") { Progress(null, R.string.free_up_waiting) }

            FreeUpPhase.FAILED -> item(key = "failed") {
                NoteCard(
                    title = stringResource(R.string.free_up_failed),
                    text = stringResource(R.string.free_up_failed_text),
                    actions = {
                        TextButton(onClick = actions.onCheck) { Text(stringResource(R.string.free_up_try_again)) }
                    },
                )
            }

            FreeUpPhase.DONE -> item(key = "done") { Done(state, actions) }

            FreeUpPhase.READY -> {
                if (state.plan.candidates.isEmpty()) {
                    item(key = "nothing") { Nothing() }
                } else {
                    item(key = "offer") { Offer(state, thumbnail, actions, onFreeUp = { confirm = true }) }
                }
                options(state, actions, onPeriods = { periods = true })
                staying(state)
            }
        }
    }
    if (confirm && state.phase == FreeUpPhase.READY) {
        ConfirmDialog(state, onConfirm = {
            confirm = false
            actions.onFreeUp()
        }, onDismiss = { confirm = false })
    }
    if (periods) {
        PeriodDialog(state.options.keepRecent, onChoose = {
            periods = false
            actions.onKeepRecent(it)
        }, onDismiss = { periods = false })
    }
}

@Composable
private fun Unavailable(state: FreeUpState, actions: FreeUpActions) {
    val text = when (state.unavailable) {
        FreeUpUnavailable.PARTIAL_ACCESS -> R.string.free_up_unavailable_partial
        FreeUpUnavailable.NO_ACCESS -> R.string.free_up_unavailable_access
        FreeUpUnavailable.MANAGED_OFF -> R.string.backup_managed_off
        FreeUpUnavailable.BACKUP_OFF, null -> R.string.free_up_unavailable_backup
    }
    val access = state.unavailable == FreeUpUnavailable.PARTIAL_ACCESS ||
        state.unavailable == FreeUpUnavailable.NO_ACCESS
    NoteCard(
        text = stringResource(text),
        actions = if (access) {
            {
                TextButton(onClick = actions.onRequestPermission) {
                    Text(stringResource(R.string.backup_permission_allow))
                }
            }
        } else {
            null
        },
    )
}

@Composable
private fun Progress(progress: FreeUpProgress?, fallback: Int = R.string.free_up_checking) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().padding(24.dp).testTag(FREE_UP_PROGRESS_TAG),
    ) {
        CircularProgressIndicator(Modifier.size(PROGRESS_SIZE))
        Text(
            when (progress) {
                is FreeUpProgress.Listing -> stringResource(
                    R.string.free_up_checking_folders,
                    progress.done,
                    progress.total,
                )

                is FreeUpProgress.Hashing -> stringResource(R.string.free_up_comparing, progress.done, progress.total)

                null -> stringResource(fallback)
            },
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** The size in large type, the newest photos that open the review, and "Free up". */
@Composable
private fun Offer(state: FreeUpState, thumbnail: DeviceThumbnail, actions: FreeUpActions, onFreeUp: () -> Unit) {
    val context = LocalContext.current
    val candidates = state.plan.candidates
    val chosen = state.selected
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            Formatter.formatShortFileSize(context, state.selectedBytes),
            style = MaterialTheme.typography.displayMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            pluralStringResource(R.plurals.free_up_ready, candidates.size, candidates.size),
            style = MaterialTheme.typography.bodyLarge,
        )
        // A preview for the eyes; TalkBack gets "Review photos" below, which does the same (SPEC §6.5).
        LazyRow(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(candidates.take(STRIP), key = { it.mediaStoreId }) { candidate ->
                Box(
                    Modifier
                        .size(STRIP_TILE)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(onClick = actions.onReview),
                ) {
                    thumbnail.Draw(candidate.item, Modifier.fillMaxSize())
                    if (candidate.mediaStoreId in state.kept) KeptVeil()
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = actions.onReview) { Text(stringResource(R.string.free_up_review)) }
            if (state.kept.isNotEmpty()) {
                Text(
                    pluralStringResource(R.plurals.free_up_chosen, chosen.size, chosen.size, candidates.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Button(
            onClick = onFreeUp,
            enabled = chosen.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().testTag(FREE_UP_BUTTON_TAG),
        ) {
            Text(stringResource(R.string.free_up_button, Formatter.formatShortFileSize(context, state.selectedBytes)))
        }
        Notes(state.trash)
    }
}

@Composable
private fun Notes(trash: Boolean) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Text(stringResource(R.string.free_up_server_note), style = MaterialTheme.typography.bodyMedium, color = muted)
    Text(
        stringResource(if (trash) R.string.free_up_trash_note else R.string.free_up_delete_note),
        style = MaterialTheme.typography.bodyMedium,
        color = muted,
    )
}

@Composable
private fun Nothing() {
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Outlined.CloudDone, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(
            stringResource(R.string.free_up_nothing),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.free_up_nothing_text),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Done(state: FreeUpState, actions: FreeUpActions) {
    val context = LocalContext.current
    val result = state.result ?: return
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            if (result.removed == 0) {
                stringResource(R.string.free_up_done_nothing)
            } else {
                pluralStringResource(
                    if (state.trash) R.plurals.free_up_done_trash else R.plurals.free_up_done_deleted,
                    result.removed,
                    result.removed,
                    Formatter.formatShortFileSize(context, result.bytes),
                )
            },
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.testTag(FREE_UP_DONE_TAG),
        )
        if (result.removed > 0 && state.trash) {
            Text(stringResource(R.string.free_up_done_trash_text), style = MaterialTheme.typography.bodyMedium)
        }
        if (result.changed > 0) {
            Text(
                pluralStringResource(R.plurals.free_up_done_changed, result.changed, result.changed),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = actions.onBack) { Text(stringResource(R.string.free_up_done)) }
            OutlinedButton(onClick = actions.onCheck) { Text(stringResource(R.string.free_up_try_again)) }
        }
    }
}

private fun LazyListScope.options(state: FreeUpState, actions: FreeUpActions, onPeriods: () -> Unit) {
    sectionHeader(R.string.free_up_section_keep)
    item(key = "keep-recent") {
        ListItem(
            headlineContent = { Text(stringResource(R.string.free_up_keep_recent)) },
            supportingContent = { Text(stringResource(periodLabel(state.options.keepRecent))) },
            modifier = Modifier.clickable(onClick = onPeriods),
        )
    }
    item(key = "keep-favorites") {
        ListItem(
            headlineContent = { Text(stringResource(R.string.free_up_keep_favorites)) },
            supportingContent = { Text(stringResource(R.string.free_up_keep_favorites_summary)) },
            trailingContent = { Switch(checked = state.options.keepFavorites, onCheckedChange = null) },
            modifier = Modifier.toggleable(
                value = state.options.keepFavorites,
                role = Role.Switch,
                onValueChange = actions.onKeepFavorites,
            ),
        )
    }
}

private fun LazyListScope.staying(state: FreeUpState) {
    val kept = FreeUpKeepReason.entries.mapNotNull { reason -> state.plan.kept[reason]?.let { reason to it } }
        .filter { it.second.count > 0 }
    if (kept.isEmpty()) return
    sectionHeader(R.string.free_up_section_staying)
    items(kept, key = { "kept-${it.first}" }) { (reason, tally) ->
        val context = LocalContext.current
        ListItem(
            headlineContent = { Text(stringResource(reasonLabel(reason))) },
            supportingContent = {
                Text(
                    stringResource(
                        R.string.free_up_tally,
                        pluralStringResource(R.plurals.backup_overview_items, tally.count, tally.count),
                        Formatter.formatShortFileSize(context, tally.bytes),
                    ),
                )
            },
        )
    }
}

@Composable
private fun ConfirmDialog(state: FreeUpState, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val count = state.selected.size
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    R.string.free_up_confirm_title,
                    pluralStringResource(R.plurals.free_up_confirm_count, count, count),
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.free_up_confirm_text))
                Text(stringResource(if (state.trash) R.string.free_up_trash_note else R.string.free_up_delete_note))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.free_up_confirm_action)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.free_up_cancel)) } },
    )
}

@Composable
private fun PeriodDialog(current: FreeUpKeepPeriod, onChoose: (FreeUpKeepPeriod) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.free_up_keep_recent)) },
        text = {
            Column(Modifier.selectableGroup()) {
                FreeUpKeepPeriod.entries.forEach { period ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = period == current,
                                role = Role.RadioButton,
                                onClick = { onChoose(period) },
                            )
                            .padding(vertical = 8.dp),
                    ) {
                        RadioButton(selected = period == current, onClick = null)
                        Text(stringResource(periodLabel(period)), modifier = Modifier.padding(start = 16.dp))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.free_up_cancel)) } },
    )
}

/** The review: every photo that would go; a tap keeps one on the device. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FreeUpReviewScreen(
    state: FreeUpState,
    thumbnail: DeviceThumbnail,
    actions: FreeUpActions,
    modifier: Modifier = Modifier,
) {
    val candidates = state.plan.candidates
    val chosen = state.selected.size
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(pluralStringResource(R.plurals.free_up_chosen, chosen, chosen, candidates.size)) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.backup_back),
                        )
                    }
                },
                actions = {
                    if (state.kept.isEmpty()) {
                        TextButton(onClick = actions.onDeselectAll) {
                            Text(stringResource(R.string.free_up_deselect_all))
                        }
                    } else {
                        TextButton(onClick = actions.onSelectAll) { Text(stringResource(R.string.free_up_select_all)) }
                    }
                },
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(TILE_MIN),
            contentPadding = PaddingValues(2.dp),
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            item(key = "hint", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    stringResource(R.string.free_up_review_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
            items(candidates, key = {
                it.mediaStoreId
            }) { candidate -> ReviewTile(candidate, state, thumbnail, actions) }
        }
    }
}

@Composable
private fun ReviewTile(
    candidate: FreeUpCandidate,
    state: FreeUpState,
    thumbnail: DeviceThumbnail,
    actions: FreeUpActions,
) {
    val keeps = candidate.mediaStoreId in state.kept
    val status = stringResource(if (keeps) R.string.free_up_item_stays else R.string.free_up_item_goes)
    Box(
        Modifier
            .padding(1.dp)
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .toggleable(value = !keeps, role = Role.Checkbox) { actions.onToggle(candidate.mediaStoreId) }
            .semantics {
                contentDescription = candidate.item.displayName
                stateDescription = status
            },
    ) {
        thumbnail.Draw(candidate.item, Modifier.fillMaxSize())
        if (keeps) {
            KeptVeil()
        } else {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .size(CHECK_SIZE),
            )
        }
        if (candidate.item.video) {
            Icon(
                Icons.Outlined.Videocam,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).size(CHECK_SIZE),
            )
        }
    }
}

/** A photo the user keeps: dimmed. */
@Composable
private fun KeptVeil() {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = KEPT_ALPHA)))
}

private fun periodLabel(period: FreeUpKeepPeriod): Int = when (period) {
    FreeUpKeepPeriod.NONE -> R.string.free_up_period_none
    FreeUpKeepPeriod.WEEK -> R.string.free_up_period_week
    FreeUpKeepPeriod.MONTH -> R.string.free_up_period_month
    FreeUpKeepPeriod.THREE_MONTHS -> R.string.free_up_period_three_months
    FreeUpKeepPeriod.SIX_MONTHS -> R.string.free_up_period_six_months
    FreeUpKeepPeriod.YEAR -> R.string.free_up_period_year
}

private fun reasonLabel(reason: FreeUpKeepReason): Int = when (reason) {
    FreeUpKeepReason.FAVORITE -> R.string.free_up_reason_favorite
    FreeUpKeepReason.RECENT -> R.string.free_up_reason_recent
    FreeUpKeepReason.CHANGED -> R.string.free_up_reason_changed
    FreeUpKeepReason.INCOMPLETE -> R.string.free_up_reason_incomplete
    FreeUpKeepReason.NOT_VERIFIED -> R.string.free_up_reason_not_verified
}

private const val STRIP = 12
private const val KEPT_ALPHA = 0.55f
private val STRIP_TILE = 72.dp
private val TILE_MIN = 96.dp
private val CHECK_SIZE = 20.dp
private val PROGRESS_SIZE = 32.dp

/** Test tags (emulator test). */
const val FREE_UP_BUTTON_TAG = "free-up-button"
const val FREE_UP_DONE_TAG = "free-up-done"
const val FREE_UP_PROGRESS_TAG = "free-up-progress"
