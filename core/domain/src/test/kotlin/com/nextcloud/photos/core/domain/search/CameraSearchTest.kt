/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.model.SmartCondition
import com.nextcloud.photos.core.model.SmartRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/**
 * The camera in search: chips for the camera and lens photos were taken with, typed in words or picked from the
 * suggestions, together with names, dates and places (iOS `CameraSearchTests`, iOS SPEC §22.3).
 */
class CameraSearchTest {
    private val context = DatePhrases.Context(LocalDate.of(2026, 11, 25), Locale.UK)
    private val anna = SearchFilter.Person(1, "Anna Schmidt")
    private val vocabulary = SearchVocabulary(
        places = listOf("Lisbon"),
        people = listOf(anna),
        cameras = listOf("Fujifilm X100V", "Canon EOS R5", "iPhone 15 Pro", "Sony ILCE-7M4"),
        lenses = listOf("XF23mmF2 R WR", "RF50mm F1.2 L USM"),
    )

    private fun read(query: String) = NaturalSearch.interpret(query, vocabulary, context)

    private fun camera(name: String) = SearchFilter.Camera(name)

    @Test
    fun aCameraByItsFullNameOrItsModel() {
        assertEquals(listOf(camera("Fujifilm X100V")), read("Fujifilm X100V"))
        assertEquals(listOf(camera("Fujifilm X100V")), read("x100v"))
        assertEquals(listOf(camera("Canon EOS R5")), read("eos r5"))
        assertEquals(listOf(camera("iPhone 15 Pro")), read("iphone 15 pro"))
    }

    @Test
    fun cameraWithPeopleDatesAndPlaces() {
        assertEquals(
            listOf(anna, SearchFilter.Place("Lisbon"), SearchDates.year(2024), camera("Fujifilm X100V")),
            read("Anna in Lisbon 2024 shot on x100v"),
        )
        // A lens too.
        assertEquals(listOf(SearchFilter.Lens("XF23mmF2 R WR")), read("photos with the XF23mmF2 R WR"))
    }

    @Test
    fun aModelTwoCamerasShareIsNotGuessed() {
        val twins = vocabulary.copy(cameras = listOf("Nikon Z6", "Other Z6"))
        assertEquals(listOf(SearchFilter.Text("z6")), NaturalSearch.interpret("z6", twins, context))
    }

    @Test
    fun suggestionsOfferCamerasAndLenses() {
        fun suggest(text: String) = SearchSuggestions.suggestions(text, vocabulary, context.today, Locale.UK)
        assertTrue(camera("Fujifilm X100V") in suggest("fuji"))
        assertEquals(camera("Fujifilm X100V"), suggest("x100").first())
        val lens = suggest("rf50")
        assertTrue(SearchFilter.Lens("RF50mm F1.2 L USM") in lens)
        // The free-text entry is always last.
        assertEquals(SearchFilter.Text("rf50"), lens.last())
    }

    @Test
    fun chipsHaveStableKeysAndSurviveEncoding() {
        assertEquals("camera:Canon EOS R5", camera("Canon EOS R5").key)
        assertEquals("lens:RF50mm", SearchFilter.Lens("RF50mm").key)
        assertTrue(camera("Canon EOS R5").structured)
        val chips = listOf(camera("Canon EOS R5"), SearchFilter.Lens("RF50mm"))
        assertEquals(chips, SearchFilter.decode(SearchFilter.encode(chips)))
        assertEquals(listOf(chips), SearchFilter.decodeSearches(SearchFilter.encodeSearches(listOf(chips))))
    }

    @Test
    fun aSavedSearchKeepsCameraAndLensAsIosConditions() {
        val rule = SmartRules.fromSearch(
            listOf(camera("Canon EOS R5"), camera("Fujifilm X100V"), SearchFilter.Lens("RF50mm")),
            ZoneOffset.UTC,
        )
        assertEquals(
            SmartRule.All(
                listOf(
                    SmartRule.AnyOf(
                        listOf(
                            SmartRule.Condition(SmartCondition.Camera("Canon EOS R5")),
                            SmartRule.Condition(SmartCondition.Camera("Fujifilm X100V")),
                        ),
                    ),
                    SmartRule.Condition(SmartCondition.Lens("RF50mm")),
                ),
            ),
            rule,
        )
    }
}
