/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.ColorLook
import com.nextcloud.photos.core.domain.editing.CropRect
import com.nextcloud.photos.core.domain.editing.EditGeometry
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.editing.SpatialEffects
import com.nextcloud.photos.core.editing.AGSL_MIN_API
import com.nextcloud.photos.core.editing.AgslColor
import com.nextcloud.photos.core.editing.AgslColor.update
import com.nextcloud.photos.core.editing.AgslMask
import com.nextcloud.photos.core.editing.AgslMask.setMask
import com.nextcloud.photos.core.editing.AgslSpatial
import com.nextcloud.photos.core.editing.AgslSpatial.setDenoise
import com.nextcloud.photos.core.editing.AgslSpatial.setDetail
import com.nextcloud.photos.core.editing.EditMasks
import com.nextcloud.photos.core.editing.RecipeRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The tint over the chosen mask, for tests that wait for it. */
internal const val MASK_TINT_TAG = "editor-mask-tint"

/** Long edge of the picture the CPU colours live on Android 12 and older: small enough for a slider to follow. */
private const val CPU_PREVIEW_PIXELS = 640
private const val DIMMED = 0.55f
private const val THIRDS = 3
private val TOUCH_SLOP = 28.dp
private val HANDLE_LENGTH = 18.dp

/**
 * [source] with the objects removed with the Erase tool filled in (EDIT-FORMAT §4.1 step 2, before everything else),
 * off the main thread; the picture shown before stays until they are (the Erase tool fills a stroke before it adds it,
 * so this finds it ready). Null while there is no picture.
 */
@Composable
internal fun rememberRetouched(source: Bitmap?, edits: PhotoEdits): Bitmap? {
    val retouch = edits.retouch
    val retouched by produceState(source, source, retouch) {
        value = if (source == null || retouch.isEmpty()) {
            source
        } else {
            withContext(Dispatchers.Default) { RecipeRenderer.renderRetouch(source, edits) }
        }
    }
    return retouched
}

/**
 * [source] auto-enhanced (EDIT-FORMAT §4.1 step 3) when [on], made off the main thread when it is turned on or the
 * picture changes: the live preview's shaders start from it, so a slider step never works it out again.
 */
@Composable
internal fun rememberAutoEnhanced(source: Bitmap?, on: Boolean): Bitmap? {
    val enhanced by produceState(source.takeUnless { on }, source, on) {
        value = if (source == null || !on) {
            source
        } else {
            withContext(Dispatchers.Default) {
                RecipeRenderer.renderAutoEnhance(source, PhotoEdits(autoEnhance = true))
            }
        }
    }
    return enhanced
}

/**
 * The picture being edited, rendered live (SPEC §7.16): the geometry on the CPU (a canvas transform), the look
 * (noise reduction, colours, sharpness, vignette) with the AGSL shaders as render effects of the layer on Android 13+
 * (no bitmap per slider step), on the CPU on a smaller copy before. With [cropping] the picture is shown without its
 * crop, under a frame that is dragged. The masks of [maskLookups] (found on [source]) are turned and cropped with the
 * picture; [highlightedMask] is tinted over it (the Masks tool, as iOS). [overlay] lies over the picture as shown (the
 * Erase tool's brush). A drag of the frame calls [onCrop] while it moves and [onCropEnd] when it is let go.
 */
@Composable
internal fun EditPreview(
    source: Bitmap,
    edits: PhotoEdits,
    cropping: Boolean,
    onCrop: (CropRect) -> Unit,
    modifier: Modifier = Modifier,
    onCropEnd: () -> Unit = {},
    maskLookups: Map<MaskKey, EditMasks.Lookup> = emptyMap(),
    highlightedMask: MaskKey? = null,
    overlay: (@Composable () -> Unit)? = null,
) {
    val geometry = remember(source, edits.rotation, edits.straighten, edits.flipped, cropping) {
        RecipeRenderer.renderGeometry(source, edits.withoutAdjustments(), crop = false)
    }
    // The crop tool shows the whole picture; elsewhere the crop is cut from it.
    val cropArea = EditGeometry.cropArea(edits, geometry.width.toDouble(), geometry.height.toDouble())
    val cut = if (cropping || cropArea == null) null else pixelArea(geometry, cropArea)
    val shown =
        remember(geometry, cut) {
            cut?.let { Bitmap.createBitmap(geometry, it.left, it.top, it.width(), it.height()) }
                ?: geometry
        }
    // The vignette stays centred on the photo, also when it is turned and cropped (it comes before the geometry).
    val plan = EditGeometry.plan(source.width, source.height, edits.withoutAdjustments(), crop = false)
    val vignetteAt = SpatialEffects.Vignette(
        centerX = plan.transform.mapX(source.width / 2.0, source.height / 2.0) - (cut?.left ?: 0),
        centerY = plan.transform.mapY(source.width / 2.0, source.height / 2.0) - (cut?.top ?: 0),
        radius = hypot(source.width.toDouble(), source.height.toDouble()) / 2,
    )
    val shownMasks = rememberShownMasks(source, maskLookups, edits, cut)
    val tint = rememberMaskTint(highlightedMask?.let { shownMasks[it] })
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val scale = min(
            constraints.maxWidth.toFloat() / shown.width,
            constraints.maxHeight.toFloat() / shown.height,
        )
        val width = with(density) { (shown.width * scale).toDp() }
        val height = with(density) { (shown.height * scale).toDp() }
        Box(Modifier.size(width, height)) {
            LookedPicture(shown, edits, shownMasks, vignetteAt, scale, Modifier.size(width, height))
            tint?.let {
                Image(
                    it,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.size(width, height).testTag(MASK_TINT_TAG),
                )
            }
            overlay?.invoke()
            if (cropping) {
                CropFrame(
                    crop = cropArea ?: CropRect.FULL,
                    locked = edits.aspectLocked,
                    pictureWidth = geometry.width.toDouble(),
                    pictureHeight = geometry.height.toDouble(),
                    onCrop = onCrop,
                    onCropEnd = onCropEnd,
                    width = width,
                    height = height,
                )
            }
        }
    }
}

/** [picture] with the look of [edits], shown [scale] times its pixels. */
@Composable
private fun LookedPicture(
    picture: Bitmap,
    edits: PhotoEdits,
    masks: Map<MaskKey, Bitmap>,
    vignetteAt: SpatialEffects.Vignette,
    scale: Float,
    modifier: Modifier,
) {
    if (Build.VERSION.SDK_INT >= AGSL_MIN_API) {
        ShaderPicture(picture, edits, masks, vignetteAt, scale, modifier)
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
        val factor = proxy.width.toDouble() / picture.width
        val look = edits.withoutGeometry()
        val fields = remember(masks) { masks.mapValues { EditMasks.field(it.value) } }
        val looked by produceState(proxy.asImageBitmap(), proxy, look, vignetteAt, fields) {
            value = withContext(Dispatchers.Default) {
                val proxyVignette = SpatialEffects.Vignette(
                    vignetteAt.centerX * factor,
                    vignetteAt.centerY * factor,
                    vignetteAt.radius * factor,
                )
                RecipeRenderer.renderLook(
                    proxy,
                    look,
                    useShader = false,
                    vignetteAt = proxyVignette,
                    masks = { fields[it.key] },
                ).asImageBitmap()
            }
        }
        Image(looked, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = modifier)
    }
}

/** The look as a chain of render effects on the layer (Android 13+): a slider step sets uniforms only. */
@RequiresApi(AgslColor.MIN_API)
@Composable
private fun ShaderPicture(
    picture: Bitmap,
    edits: PhotoEdits,
    masks: Map<MaskKey, Bitmap>,
    vignetteAt: SpatialEffects.Vignette,
    scale: Float,
    modifier: Modifier,
) {
    val colorShader = remember { AgslColor.shader(ColorLook()) }
    val filterShader = remember { AgslColor.shader(ColorLook()) }
    // One shader per mask, made once and given new uniforms after (at most MaskAdjustment.MAXIMUM).
    val maskShaders = remember { mutableListOf<RuntimeShader>() }
    val denoiseShader = remember { AgslSpatial.denoise(1f, 1f, 0.0, null) }
    val detailShader = remember { AgslSpatial.detail(1f, 1f, 0.0, 0.0, SpatialEffects.Vignette(0.0, 0.0, 1.0)) }
    val radius = SpatialEffects.colorRadius(edits[Adjustment.COLOR_NOISE_REDUCTION], picture.width, picture.height)
    // The blurred colours of the colour noise reduction, made off the main thread when its strength changes.
    val field by produceState<SpatialEffects.BlurField?>(null, picture, radius) {
        value = withContext(Dispatchers.Default) {
            val pixels = IntArray(picture.width * picture.height)
            picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
            SpatialEffects.blurField(pixels, picture.width, picture.height, radius)
        }
    }
    val look = ColorLook.of(edits)
    val luminance = edits[Adjustment.NOISE_REDUCTION]
    val sharpness = edits[Adjustment.SHARPNESS]
    val vignette = edits[Adjustment.VIGNETTE]
    val layerWidth = picture.width * scale
    val layerHeight = picture.height * scale
    val masked = edits.normalized.masks.mapNotNull { mask -> masks[mask.key]?.let { mask to it } }
    val effect = remember(look, masked, luminance, field, sharpness, vignette, vignetteAt, scale) {
        val effects = mutableListOf<RenderEffect>()
        if (luminance > 0 || field != null) {
            denoiseShader.setDenoise(layerWidth, layerHeight, luminance, field, scale = 1 / scale)
            effects += RenderEffect.createRuntimeShaderEffect(denoiseShader, AgslColor.INPUT)
        }
        // The masks come between the colour mixer and the filter (EDIT-FORMAT §4.1).
        val before = if (masked.isEmpty()) look else look.withoutFilter
        if (!before.isIdentity) {
            colorShader.update(before)
            effects += AgslColor.renderEffect(colorShader)
        }
        masked.forEachIndexed { index, (mask, bitmap) ->
            if (index == maskShaders.size) {
                maskShaders += AgslMask.shader(layerWidth, layerHeight, mask, bitmap, invert = false)
            }
            maskShaders[index].setMask(layerWidth, layerHeight, mask, bitmap, invert = false)
            effects += RenderEffect.createRuntimeShaderEffect(maskShaders[index], AgslColor.INPUT)
        }
        if (masked.isNotEmpty() && !look.filterOnly.isIdentity) {
            filterShader.update(look.filterOnly)
            effects += AgslColor.renderEffect(filterShader)
        }
        if (sharpness > 0 || vignette > 0) {
            val at = SpatialEffects.Vignette(
                vignetteAt.centerX * scale,
                vignetteAt.centerY * scale,
                vignetteAt.radius * scale,
            )
            detailShader.setDetail(layerWidth, layerHeight, sharpness, vignette, at)
            effects += RenderEffect.createRuntimeShaderEffect(detailShader, AgslColor.INPUT)
        }
        effects.reduceOrNull { inner, outer -> RenderEffect.createChainEffect(outer, inner) }?.asComposeRenderEffect()
    }
    val image = remember(picture) { picture.asImageBitmap() }
    Image(
        image,
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        modifier = modifier.graphicsLayer { renderEffect = effect },
    )
}

/** The crop tool's frame: dimmed outside, thirds inside, corner handles; corners, edges and the middle drag. */
@Composable
private fun CropFrame(
    crop: CropRect,
    locked: Boolean,
    pictureWidth: Double,
    pictureHeight: Double,
    onCrop: (CropRect) -> Unit,
    onCropEnd: () -> Unit,
    width: Dp,
    height: Dp,
) {
    val current by rememberUpdatedState(crop)
    val lockedNow by rememberUpdatedState(locked)
    val update by rememberUpdatedState(onCrop)
    val end by rememberUpdatedState(onCropEnd)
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
                    onDragEnd = { end() },
                    onDragCancel = { end() },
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

/** The part [area] of [picture] in whole pixels. */
private fun pixelArea(picture: Bitmap, area: CropRect): Rect {
    val left = (area.x * picture.width).roundToInt().coerceIn(0, picture.width - 1)
    val top = (area.y * picture.height).roundToInt().coerceIn(0, picture.height - 1)
    val right = (area.maxX * picture.width).roundToInt().coerceIn(left + 1, picture.width)
    val bottom = (area.maxY * picture.height).roundToInt().coerceIn(top + 1, picture.height)
    return Rect(left, top, right, bottom)
}
