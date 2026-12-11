/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
// The cards' design in dp and sp at 360 × 640, with iOS's colours: numbers that are the design itself.
@file:Suppress("MagicNumber")

package com.nextcloud.photos.feature.discover.memories

import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextcloud.photos.core.domain.films.YearInReview
import com.nextcloud.photos.core.domain.films.YearInReview.Card
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.people.FaceCover
import com.nextcloud.photos.feature.discover.places.PlaceCovers
import java.text.NumberFormat
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import kotlin.math.roundToInt

/**
 * One card of the year in review (as iOS `YearCard`, §15.1 MF-3): designed at 360 × 640 dp (a story's shape) and
 * scaled to fit, so it looks the same on every screen; white type over each card's own colours or its photo.
 */
@Composable
fun YearCard(card: Card, content: YearCardContent, modifier: Modifier = Modifier, animated: Boolean = false) {
    BoxWithConstraints(modifier.aspectRatio(DESIGN_WIDTH / DESIGN_HEIGHT), contentAlignment = Alignment.Center) {
        val scale = maxWidth.value / DESIGN_WIDTH
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density * scale, fontScale = 1f)) {
            Box(Modifier.requiredSize(DESIGN_WIDTH.dp, DESIGN_HEIGHT.dp).clip(RoundedCornerShape(16.dp))) {
                Background(card, content)
                Column(Modifier.fillMaxSize().padding(28.dp)) {
                    Text(
                        stringResource(R.string.year_review_title, content.review.year.toString()).uppercase(),
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.5.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    CompositionLocalProvider(LocalCountUp provides animated) { Main(card, content) }
                }
            }
        }
    }
}

@Composable
private fun Background(card: Card, content: YearCardContent) {
    val review = content.review
    val (top, bottom) = palette(card)
    val photo = when (card) {
        Card.BUSIEST_DAY -> review.busiestDay?.cover
        Card.PETS -> review.pets.firstOrNull()?.cover
        Card.FIRST_SNOW -> review.firstSnow?.fileId
        Card.FIRST_BEACH -> review.firstBeach?.fileId
        else -> null
    }
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(top, bottom))))
    when {
        card == Card.INTRO -> {
            Mosaic(review.bestOf, content, Modifier.fillMaxSize(), alpha = INTRO_MOSAIC)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(SHADE_LIGHT, top.copy(alpha = 0.85f)))))
        }

        photo != null -> {
            Photo(photo, content, Modifier.fillMaxSize())
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Transparent, SHADE_LIGHT, top.copy(alpha = 0.92f))),
                ),
            )
        }
    }
}

@Composable
@Suppress("CyclomaticComplexMethod", "LongMethod")
private fun Main(card: Card, content: YearCardContent) {
    val review = content.review
    val locale = LocalConfiguration.current.locales[0]
    val longDate = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
    when (card) {
        Card.INTRO -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                review.year.toString(),
                color = Color.White,
                fontSize = 104.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
            )
            Text(
                stringResource(R.string.year_review_intro),
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
            )
            val counts = listOfNotNull(
                pluralStringResource(R.plurals.year_review_photos, review.photos, review.photos),
                if (review.videos >
                    0
                ) {
                    pluralStringResource(R.plurals.year_review_videos, review.videos, review.videos)
                } else {
                    null
                },
            ).joinToString(" · ")
            Detail(counts)
        }

        Card.BUSIEST_DAY -> review.busiestDay?.let { day ->
            Headline(
                stringResource(R.string.year_review_busiest_day),
                countUp(day.count),
                stringResource(R.string.year_review_busiest_unit),
            )
            Detail(
                DateTimeFormatter.ofPattern(
                    DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"),
                    locale,
                ).format(day.date),
            )
        }

        Card.TOP_MONTH -> review.topMonth?.let { top ->
            Headline(
                stringResource(R.string.year_review_top_month),
                Month.of(top.month).getDisplayName(TextStyle.FULL_STANDALONE, locale),
                pluralStringResource(R.plurals.year_review_photos, top.count, top.count),
            )
            Spacer(Modifier.height(16.dp))
            MonthChart(review.months, top.month)
        }

        Card.STREAK -> review.longestStreak?.let { streak ->
            val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
            Headline(
                stringResource(R.string.year_review_streak),
                countUp(streak.days),
                stringResource(R.string.year_review_streak_unit),
            )
            Detail("${format.format(streak.start)} – ${format.format(streak.end)}")
        }

        Card.TRAVEL -> {
            Title(stringResource(R.string.year_review_travel))
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Stat(countUp(review.travel.places.size), stringResource(R.string.year_review_places))
                if (review.travel.countries.size >= 2) {
                    Stat(countUp(review.travel.countries.size), stringResource(R.string.year_review_countries))
                }
                if (review.travel.kilometres >= 1) {
                    val kilometres = countUp(review.travel.kilometres.roundToInt())
                    Stat(kilometres, stringResource(R.string.year_review_kilometres))
                }
            }
            review.travel.places.take(TRAVEL_PLACES).takeIf { it.isNotEmpty() }?.let { Detail(it.joinToString(" · ")) }
        }

        Card.PEOPLE -> {
            Title(stringResource(R.string.year_review_people))
            Spacer(Modifier.height(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (person in review.people) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Face(person, content)
                        Text(
                            person.name,
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(person.count.toString(), color = Color.White.copy(alpha = 0.85f), fontSize = 17.sp)
                    }
                }
            }
        }

        Card.PETS -> review.pets.firstOrNull()?.let { pet ->
            val unit = if (pet.name == "cat") R.string.year_review_pet_cat else R.string.year_review_pet_dog
            Headline(stringResource(R.string.year_review_pets), countUp(pet.count), stringResource(unit))
        }

        Card.FIRST_SNOW -> review.firstSnow?.let { first ->
            Title(stringResource(R.string.year_review_first_snow))
            Detail(longDate.format(first.date))
        }

        Card.FIRST_BEACH -> review.firstBeach?.let { first ->
            Title(stringResource(R.string.year_review_first_beach))
            Detail(longDate.format(first.date))
        }

        Card.FAVORITES -> Headline(
            stringResource(R.string.year_review_favorites),
            countUp(review.favorites),
            stringResource(R.string.year_review_favorites_unit),
        )

        Card.BEST_OF -> {
            Title(stringResource(R.string.year_review_best_of, review.year.toString()))
            Spacer(Modifier.height(16.dp))
            Mosaic(review.bestOf, content, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)))
        }
    }
}

/**
 * A number of a card, counting up from 0 when the card is shown (as iOS `CountUp`: 1.1 s after 0.2 s, eased), else
 * at once; grouped as the language writes numbers.
 */
@Composable
private fun countUp(value: Int): String {
    val animated = LocalCountUp.current
    val locale = LocalConfiguration.current.locales[0]
    val shown = remember(value) { Animatable(if (animated) 0f else value.toFloat()) }
    LaunchedEffect(value, animated) {
        if (animated) {
            shown.snapTo(0f)
            shown.animateTo(value.toFloat(), tween(COUNT_UP_MS, COUNT_UP_DELAY_MS, FastOutSlowInEasing))
        } else {
            shown.snapTo(value.toFloat())
        }
    }
    return NumberFormat.getIntegerInstance(locale).format(shown.value.roundToInt())
}

/** Whether the card's numbers count up: the card shown, motion not reduced, and not rendered as an image. */
private val LocalCountUp = staticCompositionLocalOf { false }

/**
 * A person's round face (as iOS: the face in the cover, a white ring): Recognize's box of the face in the cover photo,
 * else the cover's middle.
 */
@Composable
private fun Face(person: YearInReview.Count, content: YearCardContent) {
    val ring = Modifier.size(FACE.dp).border(2.dp, Color.White.copy(alpha = 0.8f), CircleShape)
    val cover = content.faces[person.name]
    if (cover != null) {
        FaceCover(cover, content.faceCovers, ring)
    } else {
        Photo(person.cover, content, ring.clip(CircleShape))
    }
}

@Composable
private fun Title(text: String) {
    Text(text, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun Headline(title: String, value: String, unit: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = Color.White.copy(alpha = 0.9f), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(value, color = Color.White, fontSize = 88.sp, fontWeight = FontWeight.Black, maxLines = 1)
        Text(unit, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Detail(text: String) {
    Text(text, color = Color.White.copy(alpha = 0.9f), fontSize = 17.sp, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Black)
        Text(label, color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp)
    }
}

/** Twelve bars, the top month bright. */
@Composable
private fun MonthChart(months: List<Int>, top: Int) {
    val most = months.max().coerceAtLeast(1)
    Row(
        Modifier.fillMaxWidth().height(CHART_HEIGHT.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        months.forEachIndexed { index, count ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(maxOf(MIN_BAR, count.toFloat() / most))
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (index + 1 == top) Color.White else Color.White.copy(alpha = 0.35f)),
            )
        }
    }
}

/** Up to nine photos, three by three. */
@Composable
private fun Mosaic(fileIds: List<Long>, content: YearCardContent, modifier: Modifier, alpha: Float = 1f) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (row in fileIds.take(MOSAIC).chunked(MOSAIC_SIDE)) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (fileId in row) Photo(fileId, content, Modifier.weight(1f).fillMaxHeight(), alpha)
                repeat(MOSAIC_SIDE - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Photo(fileId: Long, content: YearCardContent, modifier: Modifier, alpha: Float = 1f) {
    val etag = content.etags[fileId] ?: return
    Box(modifier.background(Color.Black.copy(alpha = 0.2f))) {
        content.photos.Cover(fileId, etag, null, Modifier.fillMaxSize().alpha(alpha))
    }
}

/** Each card its own colours, Nextcloud blue first (iOS's palette). */
private fun palette(card: Card): Pair<Color, Color> = when (card) {
    Card.INTRO -> Color(0f, 0.36f, 0.62f) to Color(0f, 0.51f, 0.79f)
    Card.BUSIEST_DAY -> Color(0.55f, 0.12f, 0.32f) to Color.Black
    Card.TOP_MONTH -> Color(0.95f, 0.45f, 0.2f) to Color(0.75f, 0.1f, 0.35f)
    Card.STREAK -> Color(0.36f, 0.18f, 0.75f) to Color(0.1f, 0.55f, 0.85f)
    Card.TRAVEL -> Color(0f, 0.5f, 0.45f) to Color(0.05f, 0.25f, 0.5f)
    Card.PEOPLE -> Color(0.85f, 0.3f, 0.45f) to Color(0.45f, 0.15f, 0.6f)
    Card.PETS -> Color(0.45f, 0.3f, 0.1f) to Color.Black
    Card.FIRST_SNOW -> Color(0.2f, 0.35f, 0.6f) to Color.Black
    Card.FIRST_BEACH -> Color(0f, 0.45f, 0.6f) to Color.Black
    Card.FAVORITES -> Color(0.9f, 0.2f, 0.35f) to Color(0.55f, 0.05f, 0.3f)
    Card.BEST_OF -> Color(0.08f, 0.08f, 0.12f) to Color(0f, 0.3f, 0.5f)
}

const val DESIGN_WIDTH = 360f
const val DESIGN_HEIGHT = 640f
private const val INTRO_MOSAIC = 0.55f
private const val FACE = 52
private const val COUNT_UP_MS = 1_100
private const val COUNT_UP_DELAY_MS = 200
private const val TRAVEL_PLACES = 4
private const val CHART_HEIGHT = 120
private const val MIN_BAR = 0.04f
private const val MOSAIC = 9
private const val MOSAIC_SIDE = 3
private val SHADE_LIGHT = Color.Black.copy(alpha = 0.15f)
