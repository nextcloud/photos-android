/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.labels

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.nextcloud.photos.core.data.labels.ContentRecognizer
import com.nextcloud.photos.core.data.labels.Recognition
import com.nextcloud.photos.core.domain.search.ContentLabels
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * ML Kit's image labelling and text recognition (Latin script) on the device (SR-7, SPEC §7.20), both with the models
 * bundled in the app: nothing is downloaded and no picture leaves the device. The labels are ML Kit's English names
 * ("Dog", "Beach"), kept as words by [ContentLabels].
 */
@Singleton
class MlKitContentRecognizer @Inject constructor() : ContentRecognizer {
    private val labeler by lazy {
        ImageLabeling.getClient(
            ImageLabelerOptions.Builder().setConfidenceThreshold(ContentLabels.MINIMUM_CONFIDENCE).build(),
        )
    }
    private val textRecognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override val isAvailable: Boolean = true

    override suspend fun recognize(picture: Bitmap): Recognition {
        val image = InputImage.fromBitmap(picture, 0)
        val labels = labeler.process(image).await().map { ContentLabels.Label(it.text, it.confidence) }
        val lines = textRecognizer.process(image).await().textBlocks.flatMap { block -> block.lines.map { it.text } }
        return Recognition(labels, lines)
    }
}

/** The result of a Play services task, without kotlinx-coroutines-play-services. */
private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.cancel() }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ContentRecognizerModule {
    @Binds
    abstract fun contentRecognizer(impl: MlKitContentRecognizer): ContentRecognizer
}
