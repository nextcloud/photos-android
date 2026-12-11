/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.memories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.films.YearReviewRepository
import com.nextcloud.photos.core.domain.films.YearInReview
import com.nextcloud.photos.core.model.PersonCover
import com.nextcloud.photos.feature.discover.people.PersonCovers
import com.nextcloud.photos.feature.discover.places.PlaceCovers
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A year's review and the ETags of the photos its cards show; [loaded] once looked up. */
data class YearInReviewUiState(
    val review: YearInReview? = null,
    val etags: Map<Long, String> = emptyMap(),
    val loaded: Boolean = false,
    /** The people card's faces by name: the cover photo with Recognize's box of the face. */
    val faces: Map<String, PersonCover> = emptyMap(),
)

/**
 * What a year's cards draw with: the review, the photos' ETags (for their previews), the people's faces and whether
 * the numbers count up (the card shown, motion not reduced, not for images or video).
 */
class YearCardContent(
    val review: YearInReview,
    val etags: Map<Long, String>,
    val photos: PlaceCovers,
    val faces: Map<String, PersonCover> = emptyMap(),
    val faceCovers: PersonCovers = PersonCovers.None,
)

@HiltViewModel
class YearInReviewViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val reviews: YearReviewRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow(YearInReviewUiState())
    val state: StateFlow<YearInReviewUiState> = mutableState.asStateFlow()
    private var year: Int? = null

    fun load(year: Int) {
        if (this.year == year) return
        this.year = year
        viewModelScope.launch {
            val account = accounts.currentAccount.first()
            val review = account?.let { reviews.review(it.id, year) }
            val etags = if (account != null &&
                review != null
            ) {
                reviews.etags(account.id, photosOf(review))
            } else {
                emptyMap()
            }
            val faces = if (account != null && review != null) reviews.faces(account.id, review.people) else emptyMap()
            mutableState.value = YearInReviewUiState(review, etags, loaded = true, faces = faces)
        }
    }

    private fun photosOf(review: YearInReview): List<Long> = buildList {
        addAll(review.bestOf)
        review.busiestDay?.let { add(it.cover) }
        review.people.forEach { add(it.cover) }
        review.pets.forEach { add(it.cover) }
        review.firstSnow?.let { add(it.fileId) }
        review.firstBeach?.let { add(it.fileId) }
    }.distinct()
}
