/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.memories

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.ui.CollageSource
import com.nextcloud.photos.core.ui.GuestModeStartDialog
import com.nextcloud.photos.core.ui.GuestModeViewModel
import com.nextcloud.photos.core.ui.LocalCollageLauncher
import com.nextcloud.photos.core.ui.MediaActionsViewModel
import com.nextcloud.photos.core.ui.memories.memoryAlbumTitle
import com.nextcloud.photos.core.ui.memories.memoryTitle
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.family.FamilySuggestionActions
import com.nextcloud.photos.feature.discover.family.FamilySuggestionCard
import com.nextcloud.photos.feature.discover.family.FamilySuggestionsViewModel
import com.nextcloud.photos.feature.discover.people.PersonCovers
import com.nextcloud.photos.feature.discover.people.ThroughTheYearsRowRoute
import com.nextcloud.photos.feature.discover.places.PlaceCovers
import com.nextcloud.photos.feature.discover.places.ThenAndNowRow
import com.nextcloud.photos.feature.discover.places.ThenAndNowViewModel
import com.nextcloud.photos.feature.discover.prompts.WeeklyPromptActions
import com.nextcloud.photos.feature.discover.prompts.WeeklyPromptCard
import com.nextcloud.photos.feature.discover.prompts.WeeklyPromptViewModel
import com.nextcloud.photos.core.ui.R as CoreUiR

/** The memories at the top of the Library (TL-3), switched off in Settings › Library or by "Hide memories". */
@Composable
fun MemoriesStripRoute(
    covers: MemoryCovers,
    onOpen: (Memory) -> Unit,
    onPlay: (Memory) -> Unit,
    onAll: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenYear: ((Int) -> Unit)? = null,
    viewModel: MemoriesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MemoriesStrip(
        memories = state.strip,
        covers = covers,
        actions = MemoryCardActions(onOpen = onOpen, onPlay = onPlay, onHide = viewModel::hideFromLibrary),
        onAll = onAll,
        modifier = modifier,
        seasonalYear = state.seasonalYear,
        onOpenYear = onOpenYear,
    )
}

/** Collections › Memories (SPEC §6.1, §7.12). */
@Composable
fun MemoriesRoute(
    covers: MemoryCovers,
    onOpen: (Memory) -> Unit,
    onPlay: (Memory) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    selectedId: String? = null,
    onOpenYear: ((Int) -> Unit)? = null,
    prompts: PromptSlots? = null,
    family: FamilySlots? = null,
    thenAndNow: ThenAndNowSlots? = null,
    /** The people's faces for the "Through the years" row; no row without. */
    people: PersonCovers? = null,
    viewModel: MemoriesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MemoriesScreen(
        state = state,
        covers = covers,
        actions = MemoryCardActions(onOpen = onOpen, onPlay = onPlay),
        modifier = modifier,
        onBack = onBack,
        selectedId = selectedId,
        onOpenYear = onOpenYear,
        prompt = prompts?.let { slots -> { WeeklyPromptRoute(slots) } },
        family = family?.let { slots -> { FamilyCardRoute(slots) } },
        thenAndNow = thenAndNow?.let { slots -> { ThenAndNowRowRoute(slots) } },
        throughTheYears = people?.let { covers -> { ThroughTheYearsRowRoute(covers, Modifier.padding(top = 16.dp)) } },
    )
}

/** The family library's pictures and where Review opens (SPEC §8). */
class FamilySlots(val thumbnails: PlaceCovers, val onReview: () -> Unit)

@Composable
private fun FamilyCardRoute(slots: FamilySlots, viewModel: FamilySuggestionsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    FamilySuggestionCard(
        state = state,
        thumbnails = slots.thumbnails,
        actions = FamilySuggestionActions(
            onApply = viewModel::apply,
            onDismiss = viewModel::dismiss,
            onReview = slots.onReview,
        ),
    )
}

/** The "Then and now" row of Memories (as iOS, after the trips): its spots' pictures and where a spot opens. */
class ThenAndNowSlots(val covers: PlaceCovers, val onOpenSpot: (String) -> Unit, val onSeeAll: () -> Unit)

@Composable
private fun ThenAndNowRowRoute(slots: ThenAndNowSlots, viewModel: ThenAndNowViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ThenAndNowRow(state, slots.covers, slots.onOpenSpot, slots.onSeeAll, Modifier.padding(top = 16.dp))
}

/** The weekly photo prompt's pictures and where its album opens (SPEC §8). */
class PromptSlots(val thumbnails: PlaceCovers, val onOpenAlbum: (Long) -> Unit)

@Composable
private fun WeeklyPromptRoute(slots: PromptSlots, viewModel: WeeklyPromptViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    WeeklyPromptCard(
        state = state,
        thumbnails = slots.thumbnails,
        actions = WeeklyPromptActions(
            onTurnOn = viewModel::turnOn,
            onDismissInvitation = viewModel::dismissInvitation,
            onAddPhotos = viewModel::openPicker,
            onOpenAlbum = slots.onOpenAlbum,
            onOpenHistory = viewModel::openHistory,
            onCloseHistory = viewModel::closeHistory,
            onToggle = viewModel::toggle,
            onAdd = viewModel::add,
            onClosePicker = viewModel::closePicker,
        ),
    )
}

/**
 * All memories (as iOS `MemoriesScreen`): On this day, the year in review and the trips as large cards; "No memories
 * yet" while the library has none.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoriesScreen(
    state: MemoriesUiState,
    covers: MemoryCovers,
    actions: MemoryCardActions,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    selectedId: String? = null,
    onOpenYear: ((Int) -> Unit)? = null,
    prompt: (@Composable () -> Unit)? = null,
    family: (@Composable () -> Unit)? = null,
    thenAndNow: (@Composable () -> Unit)? = null,
    throughTheYears: (@Composable () -> Unit)? = null,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.memories_title)) },
                navigationIcon = {
                    onBack?.let {
                        IconButton(onClick = it) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.memories_back))
                        }
                    }
                },
            )
        },
    ) { padding ->
        val snapshot = state.snapshot
        if (state.loaded && snapshot.isEmpty && snapshot.birthdays.isEmpty()) {
            StateMessage(
                icon = Icons.Outlined.AutoAwesome,
                title = stringResource(R.string.memories_empty_title),
                message = stringResource(R.string.memories_empty_message),
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(CARD_MIN),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            // The weekly photo prompt, or its invitation, at the top (as iOS).
            prompt?.let { card -> item(key = "prompt", span = { GridItemSpan(maxLineSpan) }) { card() } }
            // The family library's newest suggestion, under the prompt (as iOS).
            family?.let { card -> item(key = "family", span = { GridItemSpan(maxLineSpan) }) { card() } }
            section(R.string.memories_on_this_day, snapshot.onThisDay, covers, actions, selectedId)
            section(R.string.memories_year_in_review, listOfNotNull(snapshot.recap), covers, actions, selectedId)
            if (onOpenYear != null) reviewYears(snapshot.reviewYears, snapshot.recap == null, onOpenYear)
            section(R.string.memories_trips, snapshot.trips, covers, actions, selectedId)
            // Places photographed over the years (as iOS, after the trips); nothing without such places.
            thenAndNow?.let { row -> item(key = "then-and-now", span = { GridItemSpan(maxLineSpan) }) { row() } }
            // A person's face across the years (as iOS, after Then and now).
            throughTheYears?.let { row ->
                item(key = "through-the-years", span = { GridItemSpan(maxLineSpan) }) { row() }
            }
            // The people's birthdays from Contacts (as iOS, after Then and now).
            birthdays(snapshot.birthdays, state.today, covers, actions, selectedId)
        }
    }
}

/** A year in review for every year with enough photos (as iOS: "Year in review", one per year ≥ 30 photos). */
private fun LazyGridScope.reviewYears(years: List<Int>, withHeader: Boolean, onOpenYear: (Int) -> Unit) {
    if (years.isEmpty()) return
    if (withHeader) {
        item(key = "header-review", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                stringResource(R.string.memories_year_in_review),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 16.dp).semantics { heading() },
            )
        }
    }
    item(key = "review-years", span = { GridItemSpan(maxLineSpan) }) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (year in years) {
                val label = stringResource(R.string.year_review_title, year.toString())
                AssistChip(
                    onClick = { onOpenYear(year) },
                    label = { Text(label) },
                    leadingIcon = {
                        Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(AssistChipDefaults.IconSize))
                    },
                )
            }
        }
    }
}

private fun LazyGridScope.section(
    title: Int,
    memories: List<Memory>,
    covers: MemoryCovers,
    actions: MemoryCardActions,
    selectedId: String?,
) {
    if (memories.isEmpty()) return
    item(key = "header-$title", span = { GridItemSpan(maxLineSpan) }) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 16.dp).semantics { heading() },
        )
    }
    items(memories, key = { it.id }) { memory ->
        MemoryCard(
            memory,
            covers,
            actions,
            selected = memory.id == selectedId,
            modifier = Modifier.aspectRatio(CARD_RATIO),
        )
    }
}

/**
 * The top bar's actions of a memory (ME-4, as iOS `MemoryScreen`): "Play slideshow" and the "More" menu with "Save as
 * album" (where the server has albums, [canSaveAsAlbum]), "Share as link…" ([onShareLink], where links can be made),
 * "Export video…" ([onExportVideo]: the memory's film as a video), "Show on TV" ([onShowOnTv], Chromecast in gplay)
 * and the slideshow's music (none, the chosen file, or "Choose audio
 * file…").
 */
@Composable
fun MemoryActions(
    memory: Memory,
    onPlay: (Memory) -> Unit,
    canSaveAsAlbum: Boolean,
    onShareLink: ((fileIds: List<Long>, title: String) -> Unit)?,
    onShowOnTv: ((Memory) -> Unit)? = null,
    onExportVideo: ((Memory) -> Unit)? = null,
    viewModel: MemoryViewModel = hiltViewModel(),
    media: MediaActionsViewModel = hiltViewModel(),
    guest: GuestModeViewModel = hiltViewModel(),
) {
    LaunchedEffect(memory.id) { viewModel.setMemory(memory.id) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // A link reaches people outside the server: not when the organization turned sharing off (SH-4).
    val shareAllowed = media.state.collectAsStateWithLifecycle().value.shareAllowed
    val shareLink = onShareLink?.takeIf { shareAllowed }
    MemoryMessages(viewModel)
    GuestModeStartDialog(guest)
    val chooseMusic = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::chooseMusic)
    }
    val albumTitle = memoryAlbumTitle(memory)
    val fallback = memoryTitle(memory)
    var menu by remember { mutableStateOf(false) }
    IconButton(onClick = { onPlay(memory) }) {
        Icon(Icons.Outlined.Slideshow, stringResource(R.string.memories_play))
    }
    Box {
        IconButton(onClick = { menu = true }, enabled = !state.saving) {
            if (state.saving) {
                CircularProgressIndicator(Modifier.padding(12.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Default.MoreVert, stringResource(R.string.memories_more))
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (canSaveAsAlbum) {
                DropdownMenuItem(text = { Text(stringResource(R.string.memories_save_as_album)) }, onClick = {
                    menu = false
                    viewModel.saveAsAlbum(albumTitle, fallback)
                })
            }
            shareLink?.let { share ->
                DropdownMenuItem(text = { Text(stringResource(R.string.memories_share_link)) }, onClick = {
                    menu = false
                    share(memory.items, albumTitle)
                })
            }
            // The memory's film as a video to share or keep (as iOS, after Share as Link).
            onExportVideo?.let { export ->
                DropdownMenuItem(text = { Text(stringResource(R.string.memories_export_video)) }, onClick = {
                    menu = false
                    export(memory)
                })
            }
            // The slideshow on a TV with Chromecast (gplay only).
            onShowOnTv?.let { show ->
                DropdownMenuItem(text = { Text(stringResource(R.string.memories_show_on_tv)) }, onClick = {
                    menu = false
                    show(memory)
                })
            }
            // A card of the memory: its best photos, title and dates (SPEC §8).
            val collage = LocalCollageLauncher.current
            collage?.let { launcher ->
                DropdownMenuItem(text = { Text(stringResource(R.string.memories_create_card)) }, onClick = {
                    menu = false
                    launcher.open(CollageSource.Memory(memory.id))
                })
            }
            // Only this memory's photos for a guest, until the owner ends it (SPEC §8).
            DropdownMenuItem(text = { Text(stringResource(CoreUiR.string.guest_menu)) }, onClick = {
                menu = false
                guest.prepareMemory(memory.id)
            })
            HorizontalDivider()
            Text(
                stringResource(R.string.memories_music),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).semantics { heading() },
            )
            val music = state.music
            DropdownMenuItem(
                text = { Text(stringResource(R.string.memories_music_none)) },
                leadingIcon = { CheckMark(music == null) },
                onClick = {
                    menu = false
                    viewModel.clearMusic()
                },
            )
            if (music != null) {
                DropdownMenuItem(
                    text = { Text(music.title) },
                    leadingIcon = { CheckMark(true) },
                    onClick = { menu = false },
                )
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.memories_music_choose)) }, onClick = {
                menu = false
                chooseMusic.launch(arrayOf(AUDIO))
            })
        }
    }
}

@Composable
private fun CheckMark(checked: Boolean) {
    if (checked) Icon(Icons.Default.Check, contentDescription = stringResource(R.string.memories_music_chosen))
}

/** "Saved as the album …" and failures, as a short message. */
@Composable
private fun MemoryMessages(viewModel: MemoryViewModel) {
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
        viewModel.event.collect { event ->
            val text = when (event) {
                is MemoryEvent.Saved -> listOfNotNull(
                    resources.getString(R.string.memories_saved_as_album, event.name),
                    event.notOwn.takeIf { it > 0 }
                        ?.let { resources.getQuantityString(R.plurals.memories_left_out, it, it) },
                ).joinToString("\n")

                MemoryEvent.SaveFailed -> resources.getString(R.string.memories_save_failed)

                MemoryEvent.MusicFailed -> resources.getString(R.string.memories_music_failed)
            }
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }
}

/** What a memory without photos shows (they were deleted, or the day changed). */
@Composable
fun MemoryEmpty(modifier: Modifier = Modifier) {
    StateMessage(
        icon = Icons.Outlined.AutoAwesome,
        title = stringResource(R.string.memories_gone_title),
        message = stringResource(R.string.memories_gone_message),
        modifier = modifier,
    )
}

/** "12 photos and videos" under a memory. */
@Composable
fun memoryCount(memory: Memory): String =
    pluralStringResource(R.plurals.memories_items, memory.items.size, memory.items.size)

private val CARD_MIN = 240.dp
internal const val CARD_RATIO = 4f / 3f
private const val AUDIO = "audio/*"
