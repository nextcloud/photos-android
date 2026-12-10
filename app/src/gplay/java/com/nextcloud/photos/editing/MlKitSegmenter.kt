/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.editing

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.google.mlkit.vision.segmentation.subject.Subject
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.nextcloud.photos.core.domain.editing.MaskField
import com.nextcloud.photos.core.domain.editing.MaskTarget
import com.nextcloud.photos.core.editing.MaskSegmenter
import com.nextcloud.photos.core.editing.PictureObject
import com.nextcloud.photos.core.editing.Segmentation
import com.nextcloud.photos.core.logging.PhotosLog
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ExecutionException
import javax.inject.Inject
import javax.inject.Singleton
import com.google.mlkit.vision.segmentation.Segmentation as SelfieSegmentation

/**
 * The subject and the people of a photo for the editor's masks (SPEC §7.16, docs/EDIT-FORMAT.md §4.6: "Android: ML
 * Kit Subject Segmentation", "ML Kit Selfie Segmentation"), on the device. The subject model comes with Google Play
 * services (downloaded when the app is installed); until it is there the subject is "not available".
 */
@Singleton
class MlKitSegmenter @Inject constructor() : MaskSegmenter {
    override val targets: Set<MaskTarget> = setOf(MaskTarget.SUBJECT, MaskTarget.PEOPLE)

    private val subjects by lazy {
        SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build())
    }

    /** Every subject on its own, for the Erase tool's picking. */
    private val instances by lazy {
        SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder()
                .enableMultipleSubjects(
                    SubjectSegmenterOptions.SubjectResultOptions.Builder().enableConfidenceMask().build(),
                )
                .build(),
        )
    }

    private val people by lazy {
        SelfieSegmentation.getClient(
            SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build(),
        )
    }

    override fun segment(target: MaskTarget, picture: Bitmap): Segmentation {
        val image = InputImage.fromBitmap(picture, 0)
        return try {
            when (target) {
                MaskTarget.SUBJECT -> found(
                    Tasks.await(subjects.process(image)).foregroundConfidenceMask,
                    picture.width,
                    picture.height,
                )

                MaskTarget.PEOPLE -> Tasks.await(people.process(image)).let { mask ->
                    found(mask.buffer.order(ByteOrder.nativeOrder()).asFloatBuffer(), mask.width, mask.height)
                }

                else -> Segmentation.Unavailable
            }
        } catch (e: ExecutionException) {
            // The model is not downloaded yet, or Google Play services cannot run it.
            PhotosLog.w(TAG, "Segmentation of ${target.key} failed", e)
            Segmentation.Unavailable
        }
    }

    override val picksObjects: Boolean = true

    /**
     * The subjects of [picture] one by one (ML Kit's multiple subjects, the counterpart of iOS's foreground instances),
     * each a mask of the whole picture; a subject is a person when the selfie segmentation covers most of it (ML Kit
     * has no person instances).
     */
    override fun objects(picture: Bitmap): List<PictureObject> {
        val image = InputImage.fromBitmap(picture, 0)
        return try {
            val subjects = Tasks.await(instances.process(image)).subjects
            if (subjects.isEmpty()) return emptyList()
            val person = personMask(image, picture.width, picture.height)
            subjects.mapNotNull { subject -> objectOf(subject, picture.width, picture.height, person) }
        } catch (e: ExecutionException) {
            PhotosLog.w(TAG, "Finding objects failed", e)
            emptyList()
        }
    }

    private fun objectOf(subject: Subject, width: Int, height: Int, person: FloatArray?): PictureObject? {
        val confidences = subject.confidenceMask ?: return null
        confidences.rewind()
        val mask = ByteArray(width * height)
        var inside = 0
        var personal = 0
        for (row in 0 until subject.height) {
            val y = subject.startY + row
            for (column in 0 until subject.width) {
                val value = if (confidences.hasRemaining()) confidences.get() else 0f
                val x = subject.startX + column
                if (x !in 0 until width || y !in 0 until height) continue
                mask[y * width + x] = (value.coerceIn(0f, 1f) * BYTE).toInt().toByte()
                if (value > HALF) {
                    inside++
                    if (person != null && person[y * width + x] > HALF) personal++
                }
            }
        }
        if (inside == 0) return null
        return PictureObject(mask, width, height, person = personal > inside * HALF)
    }

    /** The selfie segmentation's people (0…1) at the picture's size; null when it cannot run. */
    private fun personMask(image: InputImage, width: Int, height: Int): FloatArray? = try {
        val mask = Tasks.await(people.process(image))
        val values = FloatArray(mask.width * mask.height)
        mask.buffer.order(ByteOrder.nativeOrder()).asFloatBuffer().get(values)
        if (mask.width == width && mask.height == height) {
            values
        } else {
            FloatArray(width * height) { index ->
                values[(index / width * mask.height / height) * mask.width + (index % width) * mask.width / width]
            }
        }
    } catch (e: ExecutionException) {
        PhotosLog.w(TAG, "Finding people failed", e)
        null
    }

    /** A confidence mask (0…1 per pixel) as a mask; nothing covered at least half: nothing found (as iOS). */
    private fun found(confidences: FloatBuffer?, width: Int, height: Int): Segmentation {
        if (confidences == null || width <= 0 || height <= 0) return Segmentation.NotFound
        val values = FloatArray(width * height)
        confidences.rewind()
        confidences.get(values, 0, minOf(values.size, confidences.remaining()))
        if (values.none { it > HALF }) return Segmentation.NotFound
        return Segmentation.Found(MaskField.of(values, width, height))
    }

    private companion object {
        const val TAG = "MlKitSegmenter"
        const val HALF = 0.5f
        const val BYTE = 255f
    }
}
