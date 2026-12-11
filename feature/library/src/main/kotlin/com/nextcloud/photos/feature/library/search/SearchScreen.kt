/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Camera
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardCommandKey
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateAction
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.domain.search.SearchDates
import com.nextcloud.photos.core.domain.search.SearchVocabulary
import com.nextcloud.photos.core.model.CullingTags
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.ui.OfflineBanner
import com.nextcloud.photos.core.ui.ratingChipLabel
import com.nextcloud.photos.feature.library.R
import com.nextcloud.photos.feature.library.describe
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import com.nextcloud.photos.feature.library.grid.TimelineGrid
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The Search tab (SPEC §6.1, §7.7); a photo opens the viewer over the results, with the chips encoded. */
@Composable
fun SearchRoute(
    images: TileImageLoader,
    onOpenPhoto: (fileId: Long, search: String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenPalette: (() -> Unit)? = null,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val actions = remember(viewModel, onOpenPalette) {
        SearchActions(
            onQuery = viewModel::setQuery,
            onCommit = viewModel::commit,
            onAdd = viewModel::add,
            onAddAll = viewModel::addAll,
            onSearch = viewModel::search,
            onForget = viewModel::forget,
            onClearRecents = viewModel::clearRecents,
            onChangeWords = viewModel::changeWords,
            onReplace = viewModel::replace,
            onRemove = viewModel::remove,
            onClear = viewModel::clear,
            shifted = viewModel::shifted,
            onSave = viewModel::saveSmartAlbum,
            onDismissSaved = viewModel::dismissSaved,
            onOpenPalette = onOpenPalette,
        )
    }
    SearchScreen(state, images, actions, onOpenPhoto = { onOpenPhoto(it, viewModel.encoded()) }, modifier)
}

@Composable
fun SearchScreen(
    state: SearchUiState,
    images: TileImageLoader,
    actions: SearchActions,
    onOpenPhoto: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbar = remember { SnackbarHostState() }
    val savedMessage = state.savedAs?.let { stringResource(R.string.search_saved_smart_album, it) }
    LaunchedEffect(savedMessage) {
        if (savedMessage != null) {
            snackbar.showSnackbar(savedMessage)
            actions.onDismissSaved()
        }
    }
    Box(modifier.fillMaxSize()) {
        SearchContent(state, images, actions, onOpenPhoto)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun SearchContent(
    state: SearchUiState,
    images: TileImageLoader,
    actions: SearchActions,
    onOpenPhoto: (Long) -> Unit,
) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = actions.onQuery,
            singleLine = true,
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                val palette = actions.onOpenPalette
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { actions.onQuery("") }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.search_clear))
                    }
                } else if (palette != null) {
                    IconButton(onClick = palette) {
                        Icon(
                            Icons.Outlined.KeyboardCommandKey,
                            contentDescription = stringResource(R.string.palette_open),
                        )
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { actions.onCommit() }),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        if (state.filters.isNotEmpty()) ChipBar(state, actions)
        if (!state.online) OfflineBanner()
        when {
            state.typing -> Suggestions(state.understood, state.suggestions, actions)

            state.filters.isEmpty() -> StartScreen(state.recents, actions)

            state.noResults -> StateMessage(
                icon = Icons.Outlined.SearchOff,
                title = stringResource(R.string.search_no_results_chips),
                message = stringResource(R.string.search_no_results_chips_message),
                action = StateAction(stringResource(R.string.search_clear_filters)) { actions.onClear() },
            )

            else -> {
                val resources = LocalResources.current
                val dates = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG) }
                TimelineGrid(
                    items = state.results,
                    columns = SEARCH_COLUMNS,
                    images = images,
                    onColumnsChange = {},
                    onPhotoClick = { onOpenPhoto(it.entry.fileId) },
                    describe = { photo -> describe(photo, resources, dates) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/**
 * Before anything is searched: the recent searches, else what can be searched for; and the chips that need no
 * words.
 */
@Composable
private fun StartScreen(recents: List<List<SearchFilter>>, actions: SearchActions) {
    if (recents.isEmpty()) {
        Column(Modifier.fillMaxSize()) {
            QuickChips(actions.onAdd)
            StateMessage(
                icon = Icons.Outlined.Search,
                title = stringResource(R.string.search_hint),
                message = stringResource(R.string.search_intro),
            )
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "quick") { QuickChips(actions.onAdd) }
        item(key = "header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
            ) {
                Text(
                    stringResource(R.string.search_recent),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                val clear = stringResource(R.string.search_recent_clear)
                TextButton(
                    onClick = actions.onClearRecents,
                    modifier = Modifier.semantics { contentDescription = clear },
                ) {
                    Text(stringResource(R.string.search_clear))
                }
            }
        }
        items(recents, key = { search -> search.joinToString("\n") { it.key } }) { search ->
            ListItem(
                headlineContent = { Text(search.map { chipLabel(it) }.joinToString(", "), maxLines = 2) },
                leadingContent = { Icon(Icons.Outlined.History, contentDescription = null) },
                trailingContent = {
                    IconButton(onClick = { actions.onForget(search) }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.search_recent_remove))
                    }
                },
                modifier = Modifier.clickable { actions.onSearch(search) },
            )
        }
    }
}

@Composable
private fun QuickChips(onAdd: (SearchFilter) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        listOf(SearchFilter.Favorites, SearchFilter.Videos, SearchFilter.Photos).forEach { chip ->
            SuggestionChip(
                onClick = { onAdd(chip) },
                label = { Text(chipLabel(chip)) },
                icon = { Icon(chip.icon, contentDescription = null) },
            )
        }
    }
}

/**
 * The chips for the typed words, each with what kind of thing it is (iOS suggestion rows); on top, when the words say
 * several things, the chips the whole sentence was read as (iOS `NaturalSearch`).
 */
@Composable
private fun Suggestions(understood: List<SearchFilter>, suggestions: List<SearchFilter>, actions: SearchActions) {
    val onAdd = actions.onAdd
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        if (understood.isNotEmpty()) {
            item(key = "understood") {
                Understood(understood) { actions.onAddAll(understood) }
                HorizontalDivider()
            }
        }
        items(suggestions, key = { it.key }) { chip ->
            val label = if (chip is SearchFilter.Text) {
                stringResource(R.string.search_text_suggestion, chip.text)
            } else {
                chipLabel(chip)
            }
            ListItem(
                headlineContent = { Text(label) },
                leadingContent = { Icon(chip.icon, contentDescription = null) },
                trailingContent = {
                    Text(stringResource(chip.kind), style = MaterialTheme.typography.labelMedium)
                },
                modifier = Modifier.clickable { onAdd(chip) },
            )
        }
    }
}

/** The chips a typed sentence was read as; a tap (or Return in the field) adds them all. */
@Composable
private fun Understood(chips: List<SearchFilter>, onApply: () -> Unit) {
    val labels = chips.map { chipLabel(it) }
    val description = stringResource(R.string.search_understood, labels.joinToString(", "))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onApply)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Icon(
            Icons.Outlined.Search,
            contentDescription = null,
            modifier = Modifier.align(Alignment.CenterVertically).padding(end = 8.dp),
        )
        chips.forEachIndexed { index, chip ->
            AssistChip(
                onClick = onApply,
                label = { Text(labels[index], maxLines = 1) },
                leadingIcon = { Icon(chip.icon, contentDescription = null) },
            )
        }
    }
}

/** The active chips and the number of results; a tap on a chip opens what can be changed about it. */
@Composable
private fun ChipBar(state: SearchUiState, actions: SearchActions) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(state.filters, key = { it.key }) { chip -> Chip(chip, state.vocabulary, actions) }
        }
        if (state.searched) {
            Text(
                pluralStringResource(R.plurals.search_result_count, state.count, state.count.toString()),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, end = if (actions.onSave == null) 16.dp else 0.dp),
            )
        }
        val save = actions.onSave
        if (save != null) {
            var naming by remember { mutableStateOf(false) }
            IconButton(onClick = { naming = true }, modifier = Modifier.padding(end = 4.dp)) {
                Icon(Icons.Outlined.BookmarkAdd, contentDescription = stringResource(R.string.search_save_smart_album))
            }
            if (naming) {
                val suggested = state.filters.map { chipLabel(it) }.joinToString(" · ")
                SaveSmartAlbumDialog(suggested, onSave = { name ->
                    naming = false
                    save(name)
                }, onDismiss = { naming = false })
            }
        }
    }
}

/** Names the smart album the chips are saved as (SR-5); the chips' labels are the suggested name. */
@Composable
private fun SaveSmartAlbumDialog(suggested: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(TextFieldValue(suggested, TextRange(0, suggested.length))) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.search_save_smart_album)) },
        text = {
            Column {
                Text(stringResource(R.string.search_save_smart_album_message))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.search_smart_album_name)) },
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.text) }, enabled = name.text.isNotBlank()) {
                Text(stringResource(R.string.search_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.search_cancel)) } },
    )
}

@Composable
private fun Chip(chip: SearchFilter, vocabulary: SearchVocabulary, actions: SearchActions) {
    var open by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val kind = stringResource(chip.kind)
    val label = chipLabel(chip)
    val hint = stringResource(R.string.search_chip_change)
    InputChip(
        selected = true,
        onClick = { open = true },
        label = { Text(label, maxLines = 1) },
        leadingIcon = { Icon(chip.icon, contentDescription = null) },
        trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = null) },
        modifier = Modifier.semantics { contentDescription = "$kind, $label. $hint" },
    )
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        val choose: (SearchFilter) -> Unit = { replacement ->
            open = false
            actions.onReplace(chip, replacement)
        }
        val edit = {
            open = false
            if (chip is SearchFilter.Text) editing = true else picking = true
        }
        ChipChanges(chip, vocabulary, actions, choose, edit)
        DropdownMenuItem(
            text = { Text(stringResource(R.string.search_chip_remove)) },
            leadingIcon = { Icon(Icons.Outlined.RemoveCircleOutline, contentDescription = null) },
            onClick = {
                open = false
                actions.onRemove(chip)
            },
        )
    }
    if (editing && chip is SearchFilter.Text) {
        WordsDialog(chip.text, onDone = { words ->
            editing = false
            actions.onChangeWords(chip, words)
        }, onDismiss = { editing = false })
    }
    if (picking && chip is SearchFilter.DateRange) {
        ChooseDatesDialog(chip, onChoose = { range ->
            picking = false
            actions.onReplace(chip, range)
        }, onDismiss = { picking = false })
    }
}

/** What a chip can become (iOS `SearchChipBar.changes`): the period before or after, another one of its kind. */
@Suppress("CyclomaticComplexMethod") // one branch per kind of chip
@Composable
private fun ChipChanges(
    chip: SearchFilter,
    vocabulary: SearchVocabulary,
    actions: SearchActions,
    choose: (SearchFilter) -> Unit,
    edit: () -> Unit,
) {
    when (chip) {
        is SearchFilter.DateRange -> {
            actions.shifted(chip, -1)?.let { earlier ->
                ChangeItem(dateLabel(earlier), Icons.Outlined.ChevronLeft) { choose(earlier) }
            }
            actions.shifted(chip, 1)?.let { later ->
                ChangeItem(dateLabel(later), Icons.Outlined.ChevronRight) { choose(later) }
            }
            ChangeItem(stringResource(R.string.search_chip_choose_dates), Icons.Outlined.DateRange, edit)
        }

        SearchFilter.Videos -> ChangeItem(stringResource(R.string.search_chip_photos_instead), Icons.Outlined.Image) {
            choose(SearchFilter.Photos)
        }

        SearchFilter.Photos -> ChangeItem(
            stringResource(R.string.search_chip_videos_instead),
            Icons.Outlined.Videocam,
        ) {
            choose(SearchFilter.Videos)
        }

        is SearchFilter.Person -> Alternatives(
            R.string.search_chip_other_person,
            vocabulary.people.filter {
                it.id !=
                    chip.id
            },
            choose,
        )

        is SearchFilter.Place -> Alternatives(
            R.string.search_chip_other_place,
            vocabulary.places.filter { it != chip.name }.map { SearchFilter.Place(it) },
            choose,
        )

        is SearchFilter.Tag -> Alternatives(
            R.string.search_chip_other_tag,
            vocabulary.tags.filter {
                it.id != chip.id
            },
            choose,
        )

        is SearchFilter.Album -> Alternatives(
            R.string.search_chip_other_album,
            vocabulary.albums.filter {
                it.id !=
                    chip.id
            },
            choose,
        )

        is SearchFilter.Text -> ChangeItem(stringResource(R.string.search_chip_change_words), Icons.Outlined.Edit, edit)

        // Another rating: 1–5 stars or more (as iOS).
        is SearchFilter.Rating -> Alternatives(
            R.string.search_chip_other_rating,
            (1..CullingTags.MAX_RATING).filter { it != chip.stars }.map { SearchFilter.Rating(it) },
            choose,
        )

        // The library's other cameras and lenses, most used first (as iOS).
        is SearchFilter.Camera -> Alternatives(
            R.string.search_chip_other_camera,
            vocabulary.cameras.filter { it != chip.name }.map { SearchFilter.Camera(it) },
            choose,
        )

        is SearchFilter.Lens -> Alternatives(
            R.string.search_chip_other_lens,
            vocabulary.lenses.filter { it != chip.name }.map { SearchFilter.Lens(it) },
            choose,
        )

        SearchFilter.Favorites -> return
    }
    HorizontalDivider()
}

@Composable
private fun Alternatives(title: Int, alternatives: List<SearchFilter>, choose: (SearchFilter) -> Unit) {
    if (alternatives.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    if (!expanded) {
        ChangeItem(stringResource(title), Icons.Outlined.ArrowDropDown) { expanded = true }
    } else {
        alternatives.take(MAX_ALTERNATIVES).forEach { alternative ->
            ChangeItem(chipLabel(alternative), alternative.icon) { choose(alternative) }
        }
    }
}

@Composable
private fun ChangeItem(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        onClick = onClick,
    )
}

@Composable
private fun locale(): Locale = LocalConfiguration.current.locales[0]

@Composable
private fun dateLabel(range: SearchFilter.DateRange): String = SearchDates.label(range, locale())

/** How a chip reads. */
@Composable
internal fun chipLabel(chip: SearchFilter): String = when (chip) {
    is SearchFilter.Text -> chip.text
    is SearchFilter.Place -> chip.name
    is SearchFilter.Person -> chip.name
    is SearchFilter.Tag -> chip.name
    is SearchFilter.Album -> chip.title
    is SearchFilter.DateRange -> dateLabel(chip)
    SearchFilter.Favorites -> stringResource(R.string.search_chip_favorites)
    SearchFilter.Videos -> stringResource(R.string.search_chip_videos)
    SearchFilter.Photos -> stringResource(R.string.search_chip_photos)
    is SearchFilter.Rating -> ratingChipLabel(LocalResources.current, chip.stars)
    is SearchFilter.Camera -> chip.name
    is SearchFilter.Lens -> chip.name
}

private val SearchFilter.icon: ImageVector
    get() = when (this) {
        is SearchFilter.Text -> Icons.Outlined.TextFields
        is SearchFilter.Place -> Icons.Outlined.Place
        is SearchFilter.Person -> Icons.Outlined.Person
        is SearchFilter.Tag -> Icons.AutoMirrored.Outlined.Label
        is SearchFilter.Album -> Icons.Outlined.PhotoAlbum
        is SearchFilter.DateRange -> Icons.Outlined.Event
        SearchFilter.Favorites -> Icons.Outlined.FavoriteBorder
        SearchFilter.Videos -> Icons.Outlined.Videocam
        SearchFilter.Photos -> Icons.Outlined.Image
        is SearchFilter.Rating -> Icons.Outlined.StarOutline
        is SearchFilter.Camera -> Icons.Outlined.PhotoCamera
        is SearchFilter.Lens -> Icons.Outlined.Camera
    }

private val SearchFilter.kind: Int
    get() = when (this) {
        is SearchFilter.Text -> R.string.search_kind_text
        is SearchFilter.Place -> R.string.search_kind_place
        is SearchFilter.Person -> R.string.search_kind_person
        is SearchFilter.Tag -> R.string.search_kind_tag
        is SearchFilter.Album -> R.string.search_kind_album
        is SearchFilter.DateRange -> R.string.search_kind_date
        SearchFilter.Favorites, SearchFilter.Videos, SearchFilter.Photos -> R.string.search_kind_type
        is SearchFilter.Rating -> R.string.search_kind_rating
        is SearchFilter.Camera -> R.string.search_kind_camera
        is SearchFilter.Lens -> R.string.search_kind_lens
    }

private const val SEARCH_COLUMNS = 4
private const val MAX_ALTERNATIVES = 12
