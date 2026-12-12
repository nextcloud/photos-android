/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.memories

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Cake
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.domain.memories.BirthdayMemory
import com.nextcloud.photos.core.domain.memories.Birthdays
import com.nextcloud.photos.feature.discover.R
import java.time.LocalDate

/**
 * "Birthdays" in Memories (SPEC §7.9, as iOS `BirthdaysRow`, §22.3): the named people whose birthdays are in the
 * user's Nextcloud Contacts, their photos around the day over the years, the next birthday first. On the day a card
 * says so on top ("Anna turns 8 today"). Nothing is shown without contacts, birthdays or named people.
 */
internal fun LazyGridScope.birthdays(
    birthdays: List<BirthdayMemory>,
    today: LocalDate?,
    covers: MemoryCovers,
    actions: MemoryCardActions,
    selectedId: String?,
) {
    if (birthdays.isEmpty()) return
    val full: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope) -> GridItemSpan = {
        GridItemSpan(it.maxLineSpan)
    }
    today?.let { day ->
        birthdays.filter { Birthdays.isToday(it.birthday.contact, day) }.forEach { entry ->
            item(key = "birthday-today-${entry.memory.id}", span = full) {
                BirthdayTodayCard(entry, day, onOpen = { actions.onOpen(entry.memory) })
            }
        }
    }
    item(key = "header-birthdays", span = full) {
        Text(
            stringResource(R.string.memories_birthdays),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 16.dp).semantics { heading() },
        )
    }
    items(birthdays, key = { it.memory.id }) { entry ->
        MemoryCard(
            entry.memory,
            covers,
            actions,
            selected = entry.memory.id == selectedId,
            modifier = Modifier.aspectRatio(CARD_RATIO),
        )
    }
}

/** "Today is Anna's birthday" / "Anna turns 8 today", with their birthdays to look back at. */
@Composable
internal fun BirthdayTodayCard(entry: BirthdayMemory, today: LocalDate, onOpen: () -> Unit) {
    val person = entry.birthday.person
    val title = Birthdays.age(entry.birthday.contact, today.year)?.let { age ->
        stringResource(R.string.memories_birthday_turns, person, age)
    } ?: stringResource(R.string.memories_birthday_today, person)
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clickable(role = Role.Button, onClick = onOpen),
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(Icons.Outlined.Cake, contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.memories_birthday_look_back),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}
