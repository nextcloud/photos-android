/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.memories

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.content.FileProvider
import androidx.core.graphics.scale
import com.nextcloud.photos.core.domain.films.FilmContent
import com.nextcloud.photos.core.domain.films.FilmPlan
import com.nextcloud.photos.core.ui.video.CanvasVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * The year in review's cards as files (as iOS `YearInReviewScreen.renderCards` and its export): story-shaped
 * 1080 × 1920 pictures to share, or one video of them cross-fading, each card pushing in slowly.
 */
object YearCardsExport {
    const val WIDTH = 1080
    const val HEIGHT = 1920

    /** The cards drawn at the export's size (the screen's are scaled to it). */
    fun scaled(cards: List<Bitmap>): List<Bitmap> = cards.map { card ->
        if (card.width == WIDTH && card.height == HEIGHT) card else card.scale(WIDTH, HEIGHT, filter = true)
    }

    /** Writes the cards as "2025 in review 1.png"… into a new folder of the app's shared cache; their files. */
    suspend fun writeImages(context: Context, cards: List<Bitmap>, title: String): List<File> =
        withContext(Dispatchers.IO) {
            val folder = File(File(context.cacheDir, FOLDER), UUID.randomUUID().toString()).apply { mkdirs() }
            scaled(cards).mapIndexed { index, card ->
                File(folder, "$title ${index + 1}.png").also { file ->
                    file.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
                }
            }
        }

    /** The system's share sheet for several pictures. */
    fun shareImages(context: Context, files: List<File>, chooserTitle: String): Intent {
        val uris = files.map { FileProvider.getUriForFile(context, context.packageName + PROVIDER_SUFFIX, it) }
        val send = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType(PNG)
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        uris.firstOrNull()?.let { first ->
            send.clipData =
                ClipData.newRawUri(null, first).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        }
        return Intent.createChooser(send, chooserTitle)
    }

    /** The cards' video (as iOS): each card about 3.2 s, 0.8 s cross-fades, a slow push-in, fading in and out. */
    suspend fun writeVideo(context: Context, cards: List<Bitmap>, output: File, onProgress: (Float) -> Unit) {
        val frames = scaled(cards)
        val plan = FilmPlan.ofCards(frames.size)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val shade = Paint()
        CanvasVideo(context, WIDTH, HEIGHT).export(plan.duration, output, onProgress) { canvas, time ->
            drawFrame(canvas, plan, frames, time, paint, shade)
        }
    }

    /** The frame at [time]: the cards on screen, each pushed in by its progress, then the fade from and to black. */
    @Suppress("LongParameterList") // the paints are kept across frames
    internal fun drawFrame(
        canvas: Canvas,
        plan: FilmPlan,
        cards: List<Bitmap>,
        time: Double,
        paint: Paint,
        shade: Paint,
    ) {
        canvas.drawColor(Color.BLACK)
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        for (layer in plan.layers(time)) {
            val card = (plan.segments[layer.segment].content as? FilmContent.Card)?.index?.let(cards::getOrNull)
                ?: continue
            // From the whole card to 2 % in on each side (iOS's push-in).
            val inset = (PUSH_IN * layer.progress).toFloat()
            paint.alpha = (layer.opacity.coerceIn(0.0, 1.0) * OPAQUE).toInt()
            canvas.drawBitmap(card, null, RectF(-w * inset, -h * inset, w * (1 + inset), h * (1 + inset)), paint)
        }
        val dark = 1 - plan.brightness(time)
        if (dark > 0) {
            shade.color = Color.argb((dark.coerceIn(0.0, 1.0) * OPAQUE).toInt(), 0, 0, 0)
            canvas.drawRect(0f, 0f, w, h, shade)
        }
    }

    private const val FOLDER = "films"
    private const val PROVIDER_SUFFIX = ".files"
    private const val PNG = "image/png"
    private const val PNG_QUALITY = 100
    private const val PUSH_IN = 0.02
    private const val OPAQUE = 255
}
