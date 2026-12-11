/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.memories

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.ui.memories.memoryDateLine
import com.nextcloud.photos.core.ui.memories.memoryTitle
import com.nextcloud.photos.feature.discover.R

/** Pictures of memory cards; the app draws them with the account's previews. */
fun interface MemoryCovers {
    /** The memory's cover, cropped to fill [modifier]; [large] for big cards and the header. */
    @Composable
    fun Cover(memory: Memory, large: Boolean, modifier: Modifier)

    companion object {
        /** No pictures, for previews and tests: the card's background shows. */
        val None = MemoryCovers { _, _, _ -> }
    }
}

/** What a memory card can do: open the memory, play it as a slideshow, and in the Library hide the strip. */
class MemoryCardActions(
    val onOpen: (Memory) -> Unit = {},
    val onPlay: (Memory) -> Unit = {},
    /** "Hide memories" (the strip in the Library only, TL-3); null where it does not apply. */
    val onHide: (() -> Unit)? = null,
)

/**
 * A memory as a card (SPEC §7.12, as iOS `MemoryCard`): the cover filling the card, the title and the dates on it
 * over a scrim that keeps them readable on any photo. A long press offers "Play slideshow" (and "Hide memories" in the
 * Library); TalkBack has the same as actions. [compact] for the strip at the top of the Library.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MemoryCard(
    memory: Memory,
    covers: MemoryCovers,
    actions: MemoryCardActions,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    selected: Boolean = false,
) {
    val title = memoryTitle(memory)
    val dateLine = memoryDateLine(memory)
    val count = pluralStringResource(R.plurals.memories_items, memory.items.size, memory.items.size)
    val playLabel = stringResource(R.string.memories_play)
    val hideLabel = stringResource(R.string.memories_hide)
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (compact) COMPACT_CORNER else CORNER)
    Box(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .combinedClickable(onLongClick = { menu = true }) { actions.onOpen(memory) }
            .clearAndSetSemantics {
                contentDescription = listOfNotNull(title, dateLine, count).joinToString()
                role = Role.Button
                this.selected = selected
                customActions = listOfNotNull(
                    CustomAccessibilityAction(playLabel) {
                        actions.onPlay(memory)
                        true
                    },
                    actions.onHide?.let { hide ->
                        CustomAccessibilityAction(hideLabel) {
                            hide()
                            true
                        }
                    },
                )
            }
            .testTag(MEMORY_CARD_TAG),
    ) {
        covers.Cover(memory, large = !compact, modifier = Modifier.fillMaxSize())
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, SCRIM)))
                .padding(if (compact) 8.dp else 12.dp),
        ) {
            Text(
                title,
                color = Color.White,
                style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (dateLine != null) {
                Text(
                    dateLine,
                    color = Color.White,
                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(playLabel) }, onClick = {
                menu = false
                actions.onPlay(memory)
            })
            actions.onHide?.let { hide ->
                DropdownMenuItem(text = { Text(hideLabel) }, onClick = {
                    menu = false
                    hide()
                })
            }
        }
    }
}

/**
 * The memories at the top of the Library (TL-3, as iOS `MemoriesStrip`): On this day first, then the year in review and
 * the trips, as a row of small cards, and "All memories" at the end. Nothing when there are none.
 */
@Composable
fun MemoriesStrip(
    memories: List<Memory>,
    covers: MemoryCovers,
    actions: MemoryCardActions,
    onAll: () -> Unit,
    modifier: Modifier = Modifier,
    seasonalYear: Int? = null,
    onOpenYear: ((Int) -> Unit)? = null,
) {
    val review = seasonalYear?.takeIf { onOpenYear != null }
    if (memories.isEmpty() && review == null) return
    val label = stringResource(R.string.memories_title)
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .height(STRIP_CARD_HEIGHT + STRIP_PADDING * 2)
            .testTag(MEMORIES_STRIP_TAG),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = STRIP_PADDING),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // In December and January the year's review leads (as iOS).
        if (review != null && onOpenYear != null) {
            item(key = "review-$review") {
                YearInReviewCard(
                    review,
                    onOpen = { onOpenYear(review) },
                    modifier = Modifier.width(STRIP_CARD_WIDTH).height(STRIP_CARD_HEIGHT),
                )
            }
        }
        items(memories, key = { it.id }) { memory ->
            MemoryCard(
                memory,
                covers,
                actions,
                compact = true,
                modifier = Modifier.width(STRIP_CARD_WIDTH).height(STRIP_CARD_HEIGHT),
            )
        }
        item(key = "all") {
            Column(
                Modifier
                    .size(STRIP_CARD_HEIGHT)
                    .clip(RoundedCornerShape(COMPACT_CORNER))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .combinedClickableAll(onAll, label),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.memories_all),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp),
                )
            }
        }
    }
}

/**
 * The year in review's card in the strip (as iOS `YearInReviewCard`, compact): the year large on Nextcloud blue to
 * violet, sparkles, "Year in review" below.
 */
@Composable
fun YearInReviewCard(year: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.year_review_title, year.toString())
    Box(
        modifier
            .clip(RoundedCornerShape(COMPACT_CORNER))
            .background(Brush.linearGradient(listOf(REVIEW_START, REVIEW_END)))
            .clickable(onClickLabel = label, onClick = onOpen)
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
            }
            .padding(8.dp),
    ) {
        Icon(
            Icons.Outlined.AutoAwesome,
            contentDescription = null,
            tint = Color.White.copy(alpha = SPARKLES_ALPHA),
            modifier = Modifier.align(Alignment.TopEnd).size(REVIEW_SPARKLES),
        )
        Column(Modifier.align(Alignment.BottomStart)) {
            Text(
                year.toString(),
                color = Color.White,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
                maxLines = 1,
            )
            Text(
                stringResource(R.string.memories_year_in_review),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableAll(onAll: () -> Unit, label: String): Modifier =
    combinedClickable(onClickLabel = label, onClick = onAll).clearAndSetSemantics {
        contentDescription = label
        role = Role.Button
    }

/** The memory's cover above its photos (as iOS's hero header): title and dates on the picture. */
@Composable
fun MemoryHeader(memory: Memory, covers: MemoryCovers, modifier: Modifier = Modifier) {
    val title = memoryTitle(memory)
    val dateLine = memoryDateLine(memory)
    val count = pluralStringResource(R.plurals.memories_items, memory.items.size, memory.items.size)
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .aspectRatio(HEADER_RATIO)
            .clip(RoundedCornerShape(CORNER))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clearAndSetSemantics { contentDescription = listOfNotNull(title, dateLine, count).joinToString() },
    ) {
        covers.Cover(memory, large = true, modifier = Modifier.fillMaxSize())
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, SCRIM)))
                .padding(16.dp),
        ) {
            Text(title, color = Color.White, style = MaterialTheme.typography.headlineSmall, maxLines = 2)
            Text(
                listOfNotNull(dateLine, count).joinToString(" · "),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The darkest part of the scrim under the titles: white text stays at 4.5:1 on any photo. */
private val SCRIM = Color.Black.copy(alpha = 0.6f)
private val CORNER = 16.dp
private val COMPACT_CORNER = 12.dp

// iOS's colours of the review card: Nextcloud blue to violet.
private val REVIEW_START = Color(0f, 0.36f, 0.62f)
private val REVIEW_END = Color(0.36f, 0.18f, 0.75f)
private val REVIEW_SPARKLES = 40.dp
private const val SPARKLES_ALPHA = 0.18f
private const val HEADER_RATIO = 16f / 9f
val STRIP_CARD_WIDTH: Dp = 140.dp
val STRIP_CARD_HEIGHT: Dp = 104.dp
private val STRIP_PADDING = 8.dp
const val MEMORY_CARD_TAG = "memoryCard"
const val MEMORIES_STRIP_TAG = "memoriesStrip"
