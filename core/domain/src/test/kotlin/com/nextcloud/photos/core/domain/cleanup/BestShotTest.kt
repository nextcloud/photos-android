/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.cleanup

import com.nextcloud.photos.core.domain.cleanup.BestShot.Candidate
import com.nextcloud.photos.core.domain.cleanup.BestShot.Flag
import com.nextcloud.photos.core.domain.cleanup.BestShot.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** The cases of iOS `BestShotTests`: the best shot of a series and why. */
class BestShotTest {
    @Suppress("LongParameterList")
    private fun signals(
        sharp: Float = 8f,
        subject: Float? = null,
        exposure: Float = 0.9f,
        aesthetics: Float? = 0.2f,
        faces: List<BestShot.Face> = emptyList(),
        utility: Boolean = false,
    ) = BestShot.Signals(
        sharpness = sharp,
        subjectSharpness = subject,
        exposure = exposure,
        faces = faces,
        aesthetics = aesthetics,
        isUtility = utility,
    )

    private fun face(
        open: Float = 0.9f,
        smiling: Boolean = false,
        yaw: Float = 0f,
        width: Float = 0.2f,
        x: Float = 0.3f,
    ) = BestShot.Face(
        x = x,
        y = 0.4f,
        width = width,
        height = width,
        eyesOpen = open,
        isSmiling = smiling,
        yaw = yaw,
        pitch = 0f,
        quality = 0.6f,
    )

    @Test
    fun theSharpestFrameOfASceneWinsAndSaysSo() {
        val choice = BestShot.choose(
            listOf(
                Candidate(1, signals(sharp = 7f)),
                Candidate(2, signals(sharp = 8.5f)),
                Candidate(3, signals(sharp = 7.2f)),
            ),
        )!!
        assertEquals(2L, choice.best)
        assertEquals(listOf(Reason.SHARPEST), choice.reasons)
        assertEquals(listOf(2L, 3L, 1L), choice.ranking(listOf(1, 2, 3)))
    }

    @Test
    fun aDifferenceNobodySeesIsNotCalledSharpest() {
        val choice = BestShot.choose(listOf(Candidate(1, signals(sharp = 8.0f)), Candidate(2, signals(sharp = 8.1f))))!!
        assertEquals(2L, choice.best)
        assertFalse(Reason.SHARPEST in choice.reasons)
    }

    @Test
    fun aBlinkLosesAgainstASlightlySofterFrameWithOpenEyes() {
        val choice = BestShot.choose(
            listOf(
                Candidate(1, signals(sharp = 8.6f, subject = 8.6f, faces = listOf(face(open = 0.1f)))),
                Candidate(2, signals(sharp = 8.2f, subject = 8.2f, faces = listOf(face(open = 0.95f)))),
            ),
        )!!
        assertEquals(2L, choice.best)
        assertEquals(Reason.EYES_OPEN, choice.reasons.first())
        assertFalse(Reason.SHARPEST in choice.reasons)
    }

    @Test
    fun everyoneInTheFrameSmilingAndLooking() {
        val group = listOf(
            // Someone turned away (and so is not found as a face).
            Candidate(1, signals(faces = listOf(face(), face(x = 0.6f)))),
            Candidate(
                2,
                signals(
                    faces = listOf(
                        face(smiling = true),
                        face(smiling = true, x = 0.6f),
                        face(smiling = true, x = 0.1f),
                    ),
                ),
            ),
            Candidate(3, signals(faces = listOf(face(smiling = true, yaw = 40f), face(x = 0.6f), face(x = 0.1f)))),
        )
        val choice = BestShot.choose(group)!!
        assertEquals(2L, choice.best)
        assertEquals(listOf(Reason.EVERYONE_IN_FRAME, Reason.SMILING, Reason.LOOKING_AT_CAMERA), choice.reasons)
    }

    @Test
    fun faceTooSmallToJudgeDoesNotCount() {
        // A passer-by blinking far away does not spoil the shot.
        val choice = BestShot.choose(
            listOf(
                Candidate(1, signals(sharp = 9f, faces = listOf(face(open = 0.05f, width = 0.02f)))),
                Candidate(2, signals(sharp = 7f)),
            ),
        )!!
        assertEquals(1L, choice.best)
        assertEquals(listOf(Reason.SHARPEST), choice.reasons)
    }

    @Test
    fun theUsersChoiceComesFirst() {
        val group = listOf(
            Candidate(1, signals(sharp = 9f)),
            Candidate(2, signals(sharp = 6f), isFavorite = true),
            Candidate(3, signals(sharp = 7f), flag = Flag.PICK),
        )
        assertEquals(2L, BestShot.choose(group)?.best)
        assertEquals(Reason.FAVORITE, BestShot.choose(group)?.reasons?.first())
        val noFavorite = group.map { it.copy(isFavorite = false) }
        assertEquals(3L, BestShot.choose(noFavorite)?.best)
        assertEquals(Reason.PICKED, BestShot.choose(noFavorite)?.reasons?.first())
        // Two favourites: the better of them.
        val twoFavorites = group.mapIndexed { i, c -> if (i == 0) c.copy(isFavorite = true) else c }
        assertEquals(1L, BestShot.choose(twoFavorites)?.best)
    }

    @Test
    fun aRejectedShotIsNeverSuggestedWhileThereIsAnother() {
        val group = listOf(Candidate(1, signals(sharp = 9f), flag = Flag.REJECT), Candidate(2, signals(sharp = 6f)))
        assertEquals(2L, BestShot.choose(group)?.best)
        assertEquals(1L, BestShot.choose(group.map { it.copy(flag = Flag.REJECT) })?.best)
    }

    @Test
    fun withoutAnalysisTheOldRuleHolds() {
        // The best aesthetics score, else the middle shot.
        val rated = listOf(Candidate(1, quality = 0.1f), Candidate(2, quality = 0.4f), Candidate(3))
        assertEquals(2L, BestShot.choose(rated)?.best)
        assertEquals(2L, BestShot.choose(listOf(Candidate(1), Candidate(2), Candidate(3)))?.best)
        assertEquals(emptyList<Reason>(), BestShot.choose(listOf(Candidate(1), Candidate(2), Candidate(3)))?.reasons)
        assertNull(BestShot.choose(emptyList()))
    }

    @Test
    fun analysedShotsBeatOnesNotAnalysedYet() {
        val choice = BestShot.choose(listOf(Candidate(1, quality = 0.9f), Candidate(2, signals())))!!
        assertEquals(2L, choice.best)
        assertNull(choice.scores[1])
        assertEquals(listOf(2L, 1L), choice.ranking(listOf(1, 2)))
    }

    @Test
    fun documentsAreChosenForBeingLegible() {
        // A receipt photographed three times: the sharp one, even if the blurry one "looks nicer".
        val choice = BestShot.choose(
            listOf(
                Candidate(1, signals(sharp = 6f, aesthetics = 0.6f, utility = true)),
                Candidate(2, signals(sharp = 9f, aesthetics = -0.4f, utility = true)),
                Candidate(3, signals(sharp = 7f, aesthetics = 0.1f, utility = true)),
            ),
        )!!
        assertEquals(2L, choice.best)
    }

    @Test
    fun exposureAndCompositionAreReasonsToo() {
        val choice = BestShot.choose(
            listOf(
                Candidate(1, signals(exposure = 0.4f, aesthetics = 0.0f)),
                Candidate(2, signals(exposure = 0.95f, aesthetics = 0.4f)),
            ),
        )!!
        assertEquals(2L, choice.best)
        assertEquals(listOf(Reason.WELL_EXPOSED, Reason.BEST_COMPOSED), choice.reasons)
    }

    @Test
    fun theSubjectsSharpnessCountsMoreThanTheBackgrounds() {
        // Frame 1: the background in focus, the face soft (missed focus); frame 2 the other way round.
        val choice = BestShot.choose(
            listOf(
                Candidate(1, signals(sharp = 9f, subject = 6f, faces = listOf(face()))),
                Candidate(2, signals(sharp = 7.5f, subject = 8.5f, faces = listOf(face()))),
            ),
        )!!
        assertEquals(2L, choice.best)
        assertEquals(listOf(Reason.SHARPEST), choice.reasons)
    }

    @Test
    fun atMostThreeReasons() {
        val choice = BestShot.choose(
            listOf(
                Candidate(
                    1,
                    signals(
                        sharp = 6f,
                        exposure = 0.3f,
                        aesthetics = -0.3f,
                        faces = listOf(face(open = 0.1f, yaw = 40f)),
                    ),
                ),
                Candidate(
                    2,
                    signals(
                        sharp = 9f,
                        exposure = 0.95f,
                        aesthetics = 0.5f,
                        faces = listOf(face(smiling = true), face(x = 0.6f)),
                    ),
                ),
            ),
        )!!
        assertEquals(BestShot.MAXIMUM_REASONS, choice.reasons.size)
        assertEquals(Reason.EYES_OPEN, choice.reasons.first())
    }

    /** Android has no aesthetics score: sharpness and exposure alone decide, as on iOS for equal aesthetics. */
    @Test
    fun withoutAestheticsSharpnessAndExposureDecide() {
        val choice = BestShot.choose(
            listOf(
                Candidate(1, signals(sharp = 7f, exposure = 0.95f, aesthetics = null)),
                Candidate(2, signals(sharp = 9f, exposure = 0.9f, aesthetics = null)),
                Candidate(3, signals(sharp = 9f, exposure = 0.3f, aesthetics = null)),
            ),
        )!!
        assertEquals(2L, choice.best)
        assertEquals(listOf(Reason.SHARPEST, Reason.WELL_EXPOSED), choice.reasons)
    }
}
