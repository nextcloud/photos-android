/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import com.nextcloud.photos.core.model.SearchFilter

/** What the search screen does with chips (SR-1, SR-2). */
data class SearchActions(
    val onQuery: (String) -> Unit = {},
    val onCommit: () -> Unit = {},
    val onAdd: (SearchFilter) -> Unit = {},
    /** Adds the chips a typed sentence was read as. */
    val onAddAll: (List<SearchFilter>) -> Unit = {},
    /** Searches for these chips (a recent search). */
    val onSearch: (List<SearchFilter>) -> Unit = {},
    val onForget: (List<SearchFilter>) -> Unit = {},
    val onClearRecents: () -> Unit = {},
    val onChangeWords: (SearchFilter.Text, String) -> Unit = { _, _ -> },
    val onReplace: (SearchFilter, SearchFilter) -> Unit = { _, _ -> },
    val onRemove: (SearchFilter) -> Unit = {},
    val onClear: () -> Unit = {},
    /** The period before (-1) or after (+1) a date chip, null when there is none. */
    val shifted: (SearchFilter.DateRange, Int) -> SearchFilter.DateRange? = { _, _ -> null },
    /** Saves the chips as a smart album with this name (SR-5); null where it cannot be saved. */
    val onSave: ((String) -> Unit)? = null,
    val onDismissSaved: () -> Unit = {},
    /** Opens the command palette (the Search tab's button, as iOS's ⌘ button); null where there is none. */
    val onOpenPalette: (() -> Unit)? = null,
)
