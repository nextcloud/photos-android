/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.memories

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.ui.rememberReducedMotion
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.people.PersonCovers
import com.nextcloud.photos.feature.discover.places.PlaceCovers

/** The year in review of [year] (SPEC §8, as iOS §15.1 MF-3). */
@Composable
fun YearInReviewRoute(
    year: Int,
    photos: PlaceCovers,
    onBack: () -> Unit,
    onPlayFilm: (memoryId: String) -> Unit,
    modifier: Modifier = Modifier,
    faces: PersonCovers = PersonCovers.None,
    viewModel: YearInReviewViewModel = hiltViewModel(key = "year-$year"),
) {
    LaunchedEffect(year) { viewModel.load(year) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    YearInReviewScreen(
        year,
        state,
        photos,
        onBack,
        onPlayFilm = { onPlayFilm("recap-$year") },
        modifier = modifier,
        faces = faces,
    )
}

/**
 * Swipeable story-shaped cards (as iOS `YearInReviewScreen`): the year's numbers, each card scaled to fit, page dots;
 * the top bar plays the year's film (its recap memory).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YearInReviewScreen(
    year: Int,
    state: YearInReviewUiState,
    photos: PlaceCovers,
    onBack: () -> Unit,
    onPlayFilm: () -> Unit,
    modifier: Modifier = Modifier,
    initialPage: Int = 0,
    faces: PersonCovers = PersonCovers.None,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.year_review_title, year.toString())) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.memories_back))
                    }
                },
                actions = {
                    if (state.review != null) {
                        IconButton(onClick = onPlayFilm) {
                            Icon(Icons.Default.PlayArrow, stringResource(R.string.year_review_play_film))
                        }
                    }
                },
            )
        },
    ) { padding ->
        val review = state.review
        when {
            !state.loaded -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            review == null -> StateMessage(
                icon = Icons.Outlined.AutoAwesome,
                title = stringResource(R.string.year_review_empty),
                message = "",
                modifier = Modifier.padding(padding),
            )

            else -> {
                val cards = review.cards
                val pager = rememberPagerState(initialPage) { cards.size }
                val content = YearCardContent(review, state.etags, photos, state.faces, faces)
                // Numbers count up on the card shown, each time it is shown (as iOS); not with reduced motion.
                val reducedMotion = rememberReducedMotion()
                Column(Modifier.fillMaxSize().padding(padding)) {
                    HorizontalPager(
                        state = pager,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 24.dp),
                        pageSpacing = 12.dp,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) { page ->
                        Box(Modifier.fillMaxSize().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            YearCard(cards[page], content, animated = page == pager.currentPage && !reducedMotion)
                        }
                    }
                    PageDots(cards.size, pager.currentPage)
                }
            }
        }
    }
}

@Composable
private fun PageDots(count: Int, current: Int) {
    val description = stringResource(R.string.year_review_page, current + 1, count)
    Row(
        Modifier.fillMaxWidth().padding(12.dp).semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        repeat(count) { index ->
            val color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (index == current) 1f else DOT_ALPHA)
            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        }
    }
}

private const val DOT_ALPHA = 0.3f
