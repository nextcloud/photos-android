/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import com.nextcloud.photos.core.domain.editing.ColorAdjust
import com.nextcloud.photos.core.domain.editing.CropRect
import com.nextcloud.photos.core.domain.editing.EditGeometry
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.editing.AgslColor
import com.nextcloud.photos.core.editing.AgslColor.update
import com.nextcloud.photos.core.editing.RecipeRenderer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Long edge of the picture the CPU colours live on Android 12 and older: small enough for a slider to follow. */
private const val CPU_PREVIEW_PIXELS = 640
private const val DIMMED = 0.55f
private const val THIRDS = 3
private val TOUCH_SLOP = 28.dp
private val HANDLE_LENGTH = 18.dp

/**
 * The picture being edited, rendered live (SPEC §7.16): the geometry on the CPU (a canvas transform), the colours
 * with the AGSL shader as a render effect of the layer on Android 13+ (no bitmap per slider step), on the CPU on a
 * smaller copy before. With [cropping] the picture is shown without its crop, under a frame that is dragged.
 */
@Composable
internal fun EditPreview(
    source: Bitmap,
    edits: PhotoEdits,
    cropping: Boolean,
    onCrop: (CropRect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val geometry = remember(source, edits.rotation, edits.straighten, edits.flipped, cropping) {
        RecipeRenderer.renderGeometry(source, edits.withoutAdjustments(), crop = false)
    }
    // The crop tool shows the whole picture; elsewhere the crop is cut from it.
    val cropArea = EditGeometry.cropArea(edits, geometry.width.toDouble(), geometry.height.toDouble())
    val shown = remember(geometry, cropArea, cropping) {
        if (cropping || cropArea == null) geometry else crop(geometry, cropArea)
    }
    val adjust = ColorAdjust.of(edits)
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val scale = min(
            constraints.maxWidth.toFloat() / shown.width,
            constraints.maxHeight.toFloat() / shown.height,
        )
        val width = with(density) { (shown.width * scale).toDp() }
        val height = with(density) { (shown.height * scale).toDp() }
        Box(Modifier.size(width, height)) {
            ColoredPicture(shown, adjust, Modifier.size(width, height))
            if (cropping) {
                CropFrame(
                    crop = cropArea ?: CropRect.FULL,
                    locked = edits.aspectLocked,
                    pictureWidth = geometry.width.toDouble(),
                    pictureHeight = geometry.height.toDouble(),
                    onCrop = onCrop,
                    width = width,
                    height = height,
                )
            }
        }
    }
}

@Composable
private fun ColoredPicture(picture: Bitmap, adjust: ColorAdjust, modifier: Modifier) {
    if (Build.VERSION.SDK_INT >= AgslColor.MIN_API) {
        // One shader for the editor: a slider step only sets its uniforms.
        val shader = remember { AgslColor.shader(ColorAdjust()) }
        val effect = remember(adjust) {
            if (adjust.isIdentity) {
                null
            } else {
                shader.update(adjust)
                AgslColor.renderEffect(shader).asComposeRenderEffect()
            }
        }
        val image = remember(picture) { picture.asImageBitmap() }
        Image(
            image,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = modifier.graphicsLayer { renderEffect = effect },
        )
    } else {
        val proxy = remember(picture) {
            val longEdge = max(picture.width, picture.height)
            if (longEdge <= CPU_PREVIEW_PIXELS) {
                picture
            } else {
                val factor = CPU_PREVIEW_PIXELS.toFloat() / longEdge
                picture.scale((picture.width * factor).roundToInt(), (picture.height * factor).roundToInt())
            }
        }
        val colored = remember(proxy, adjust) { RecipeRenderer.renderColor(proxy, adjust).asImageBitmap() }
        Image(colored, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = modifier)
    }
}

/** The crop tool's frame: dimmed outside, thirds inside, corner handles; corners, edges and the middle drag. */
@Composable
private fun CropFrame(
    crop: CropRect,
    locked: Boolean,
    pictureWidth: Double,
    pictureHeight: Double,
    onCrop: (CropRect) -> Unit,
    width: Dp,
    height: Dp,
) {
    val current by rememberUpdatedState(crop)
    val lockedNow by rememberUpdatedState(locked)
    val update by rememberUpdatedState(onCrop)
    val description = stringResource(R.string.editor_crop_frame)
    val slop = with(LocalDensity.current) { TOUCH_SLOP.toPx() }
    val handle = with(LocalDensity.current) { HANDLE_LENGTH.toPx() }
    Canvas(
        Modifier
            .size(width, height)
            .semantics { contentDescription = description }
            .pointerInput(pictureWidth, pictureHeight) {
                var start = CropRect.FULL
                var grabbed = CropRect.Handle.MOVE
                var total = Offset.Zero
                detectDragGestures(
                    onDragStart = { position ->
                        start = current
                        grabbed = hit(start, position, Size(size.width.toFloat(), size.height.toFloat()), slop)
                        total = Offset.Zero
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        total += amount
                        val aspect = if (lockedNow) start.pixelAspect(pictureWidth, pictureHeight) else null
                        update(
                            start.dragged(
                                grabbed,
                                dx = total.x / size.width.toDouble(),
                                dy = total.y / size.height.toDouble(),
                                lockedAspect = aspect,
                                pictureWidth = pictureWidth,
                                pictureHeight = pictureHeight,
                            ),
                        )
                    },
                )
            },
    ) {
        drawCropFrame(crop, handle)
    }
}

private fun DrawScope.drawCropFrame(crop: CropRect, handle: Float) {
    val left = (crop.x * size.width).toFloat()
    val top = (crop.y * size.height).toFloat()
    val right = (crop.maxX * size.width).toFloat()
    val bottom = (crop.maxY * size.height).toFloat()
    val dim = Color.Black.copy(alpha = DIMMED)
    drawRect(dim, Offset.Zero, Size(size.width, top))
    drawRect(dim, Offset(0f, bottom), Size(size.width, size.height - bottom))
    drawRect(dim, Offset(0f, top), Size(left, bottom - top))
    drawRect(dim, Offset(right, top), Size(size.width - right, bottom - top))
    val thin = 1.dp.toPx()
    val grid = Color.White.copy(alpha = DIMMED)
    for (step in 1 until THIRDS) {
        val x = left + (right - left) * step / THIRDS
        val y = top + (bottom - top) * step / THIRDS
        drawLine(grid, Offset(x, top), Offset(x, bottom), thin)
        drawLine(grid, Offset(left, y), Offset(right, y), thin)
    }
    drawRect(Color.White, Offset(left, top), Size(right - left, bottom - top), style = Stroke(thin * 2))
    val thick = 3.dp.toPx()
    val length = min(handle, min(right - left, bottom - top) / 2)
    for ((x, dx) in listOf(left to 1f, right to -1f)) {
        for ((y, dy) in listOf(top to 1f, bottom to -1f)) {
            drawLine(Color.White, Offset(x, y), Offset(x + dx * length, y), thick)
            drawLine(Color.White, Offset(x, y), Offset(x, y + dy * length), thick)
        }
    }
}

/** Which part of the frame [crop] a touch at [position] grabs: a corner, an edge, else the whole frame. */
@Suppress("CyclomaticComplexMethod") // four corners, four edges, the middle
internal fun hit(crop: CropRect, position: Offset, size: Size, slop: Float): CropRect.Handle {
    val left = (crop.x * size.width).toFloat()
    val top = (crop.y * size.height).toFloat()
    val right = (crop.maxX * size.width).toFloat()
    val bottom = (crop.maxY * size.height).toFloat()
    val nearLeft = abs(position.x - left) < slop
    val nearRight = abs(position.x - right) < slop && !nearLeft
    val nearTop = abs(position.y - top) < slop
    val nearBottom = abs(position.y - bottom) < slop && !nearTop
    val inX = position.x > left - slop && position.x < right + slop
    val inY = position.y > top - slop && position.y < bottom + slop
    return when {
        nearLeft && nearTop -> CropRect.Handle.TOP_LEFT
        nearRight && nearTop -> CropRect.Handle.TOP_RIGHT
        nearLeft && nearBottom -> CropRect.Handle.BOTTOM_LEFT
        nearRight && nearBottom -> CropRect.Handle.BOTTOM_RIGHT
        nearLeft && inY -> CropRect.Handle.LEFT
        nearRight && inY -> CropRect.Handle.RIGHT
        nearTop && inX -> CropRect.Handle.TOP
        nearBottom && inX -> CropRect.Handle.BOTTOM
        else -> CropRect.Handle.MOVE
    }
}

/** The part [area] of [picture], on whole pixels. */
private fun crop(picture: Bitmap, area: CropRect): Bitmap {
    val left = (area.x * picture.width).roundToInt().coerceIn(0, picture.width - 1)
    val top = (area.y * picture.height).roundToInt().coerceIn(0, picture.height - 1)
    val right = (area.maxX * picture.width).roundToInt().coerceIn(left + 1, picture.width)
    val bottom = (area.maxY * picture.height).roundToInt().coerceIn(top + 1, picture.height)
    return Bitmap.createBitmap(picture, left, top, right - left, bottom - top)
}
