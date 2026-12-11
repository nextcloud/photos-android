/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.prompts

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.extras.PromptThemes
import com.nextcloud.photos.core.data.extras.WeeklyPromptConfig
import com.nextcloud.photos.core.data.extras.WeeklyPromptReminders
import com.nextcloud.photos.core.data.extras.WeeklyPromptRepository
import com.nextcloud.photos.core.data.extras.firstDayOfWeek
import com.nextcloud.photos.core.domain.extras.WeeklyPrompt
import com.nextcloud.photos.core.domain.extras.WeeklyPrompts
import com.nextcloud.photos.core.model.TimelineEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** A week shown on the card or in the history: its theme's texts and what was added to it. */
data class PromptWeekUi(
    val prompt: WeeklyPrompt,
    val title: String,
    val hint: String,
    val albumName: String,
    val albumId: Long? = null,
    /** The album's photos of that week, newest first. */
    val photos: List<TimelineEntry> = emptyList(),
)

/** The photos of the week to choose from, and which are in the album already. */
data class PromptPicker(
    val week: PromptWeekUi,
    val photos: List<TimelineEntry>? = null,
    val inAlbum: Set<Long> = emptySet(),
    val chosen: Set<Long> = emptySet(),
    val saving: Boolean = false,
    val failed: Boolean = false,
)

/** What the prompt card and its sheets do. */
data class WeeklyPromptActions(
    val onTurnOn: () -> Unit = {},
    val onDismissInvitation: () -> Unit = {},
    val onAddPhotos: (PromptWeekUi) -> Unit = {},
    val onOpenAlbum: ((Long) -> Unit)? = null,
    val onOpenHistory: () -> Unit = {},
    val onCloseHistory: () -> Unit = {},
    val onToggle: (Long) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onClosePicker: () -> Unit = {},
)

data class WeeklyPromptUiState(
    val config: WeeklyPromptConfig = WeeklyPromptConfig(),
    val current: PromptWeekUi? = null,
    val history: List<PromptWeekUi>? = null,
    val picker: PromptPicker? = null,
)

/** The weekly photo prompt in Memories (SPEC §8, as iOS §16.7.3 `WeeklyPromptCard`). */
@HiltViewModel
@Suppress("TooManyFunctions") // one action per control of the card, the picker and the history
class WeeklyPromptViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val prompts: WeeklyPromptRepository,
    private val reminders: WeeklyPromptReminders,
    private val clock: Clock,
) : ViewModel() {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val showHistory = MutableStateFlow(false)
    private val picker = MutableStateFlow<PromptPicker?>(null)

    private fun today() = clock.instant().atZone(zone).toLocalDate()

    private fun texts(prompt: WeeklyPrompt) = PromptWeekUi(
        prompt = prompt,
        title = PromptThemes.title(context.resources, prompt.theme),
        hint = PromptThemes.hint(context.resources, prompt.theme),
        albumName = PromptThemes.albumName(context.resources, prompt),
    )

    private fun week(prompt: WeeklyPrompt): Flow<PromptWeekUi> {
        val texts = texts(prompt)
        return accounts.currentAccount.flatMapLatest { account ->
            if (account == null) {
                flowOf(texts)
            } else {
                prompts.week(account.id, prompt, texts.albumName, zone).map { week ->
                    texts.copy(albumId = week.album?.id, photos = week.photos)
                }
            }
        }
    }

    private val history: Flow<List<PromptWeekUi>?> = combine(showHistory, prompts.config) { show, config ->
        show to config
    }.flatMapLatest { (show, config) ->
        if (!show) return@flatMapLatest flowOf(null)
        val since = config.enabledSince?.let(LocalDate::ofEpochDay) ?: today()
        val weeks = WeeklyPrompts.history(since, today(), firstDayOfWeek())
        if (weeks.isEmpty()) flowOf(emptyList()) else combine(weeks.map(::week)) { it.toList() }
    }

    val state: StateFlow<WeeklyPromptUiState> = combine(
        prompts.config,
        prompts.config.flatMapLatest {
            if (it.enabled) week(WeeklyPrompts.prompt(today(), firstDayOfWeek())) else flowOf(null)
        },
        history,
        picker,
    ) { config, current, history, picker ->
        WeeklyPromptUiState(config, current, history, picker)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), WeeklyPromptUiState())

    /** "Turn On" from the invitation (the reminder stays off, as iOS). */
    fun turnOn() {
        viewModelScope.launch {
            prompts.setEnabled(true, today())
            reminders.reschedule()
        }
    }

    fun dismissInvitation() {
        viewModelScope.launch { prompts.dismissInvitation() }
    }

    fun openHistory() {
        showHistory.value = true
    }

    fun closeHistory() {
        showHistory.value = false
    }

    /** "Add Photos": the user's own photos and videos of the week; the ones in the album already are marked. */
    fun openPicker(week: PromptWeekUi) {
        picker.value = PromptPicker(week)
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val photos = prompts.photosTaken(account.id, week.prompt, zone)
            val inAlbum = week.albumId?.let { prompts.week(account.id, week.prompt, week.albumName, zone).first() }
                ?.photos?.mapTo(HashSet()) { it.fileId }.orEmpty()
            picker.update { it?.copy(photos = photos, inAlbum = inAlbum) }
        }
    }

    fun toggle(fileId: Long) = picker.update { current ->
        current?.copy(chosen = if (fileId in current.chosen) current.chosen - fileId else current.chosen + fileId)
    }

    fun closePicker() {
        picker.value = null
    }

    /** Adds the chosen photos to the week's album (made when missing); this week is then done, no reminder for it. */
    fun add() {
        val current = picker.value ?: return
        if (current.chosen.isEmpty() || current.saving) return
        picker.value = current.copy(saving = true, failed = false)
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val ok = runCatching { prompts.add(account.id, current.week.albumName, current.chosen.toList()) }.isSuccess
            if (ok) {
                picker.value = null
                reminders.reschedule()
            } else {
                picker.update { it?.copy(saving = false, failed = true) }
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
