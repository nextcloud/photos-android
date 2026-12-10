/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import java.security.MessageDigest
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Fills in the masked part of a square picture ([DiffusionFill]; tests use engines of their own). */
interface InpaintingEngine {
    /** Names the engine and its version in the keys of filled areas: another engine never reuses another's result. */
    val identifier: String

    /** The side of the square picture the engine works on, in pixels. */
    val side: Int

    /**
     * [pixels] is side × side ARGB (sRGB, rows from the top), [holes] side × side (not 0: fill in). Returns the
     * picture with the holes filled in; only those are used.
     */
    fun fill(pixels: IntArray, holes: ByteArray): IntArray
}

/** A rectangle of whole pixels. */
data class PixelWindow(val left: Int, val top: Int, val width: Int, val height: Int) {
    val right: Int get() = left + width
    val bottom: Int get() = top + height
}

/**
 * The Erase tool's rendering step (SPEC §7.16, as iOS `Inpainting`, docs/EDIT-FORMAT.md §4.9): fills in the strokes of
 * a recipe's `retouch` on any picture of the photo (the editor's, a grid preview, the original on save), before the
 * colours and the geometry.
 *
 * Each stroke is filled in a square window around it with room for context (2.2 × the stroke, at least the engine's
 * side at the picture's own resolution: small objects are filled at full detail, large ones scaled down), and only its
 * area is blended in with a soft edge. Strokes apply in order, each on the result of the ones before; earlier strokes
 * that touch a new one are filled again with it (one hole, no seam). Filled areas are kept by what they were made
 * from, so changing colours, undo and the next rendition never fill again.
 */
@Suppress("TooManyFunctions") // windows, masks, resampling and the blend, each small
object Inpainting {
    /** The fill the app uses: classic image processing, no machine-learning model (as iOS). */
    @Volatile
    var engine: InpaintingEngine = DiffusionFill()

    /** How much every stroke grows, in the engine's pixels: a brushed object's soft edge goes with it. */
    const val MINIMUM_GROWTH = 4.0
    private const val CONTEXT = 2.2
    private const val NEAR = 4.0
    private const val NEAR_PIXELS = 2.0
    private const val EDGE_GROWTH = 2.0
    private const val EDGE_SIGMA = 1.5
    private const val SIGMAS = 3
    private const val CACHE_SIZE = 24
    private const val FINGERPRINT = 8
    private const val HASH_BYTES = 12
    private const val HALF = 0.5
    private const val ON: Byte = 1

    private val cache = object : LinkedHashMap<String, Patch>(CACHE_SIZE, 1f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Patch>?) = size > CACHE_SIZE
    }

    /**
     * [pixels] (ARGB, [width] × [height]) with [strokes] filled in: a new array, or [pixels] itself when there is
     * nothing to fill.
     */
    fun apply(
        pixels: IntArray,
        width: Int,
        height: Int,
        strokes: List<RetouchStroke>,
        engine: InpaintingEngine = this.engine,
    ): IntArray {
        if (strokes.isEmpty() || width <= 0 || height <= 0) return pixels
        val output = pixels.copyOf()
        var key = "${engine.identifier}|${fingerprint(pixels, width, height)}"
        strokes.forEachIndexed { index, stroke ->
            key = hash("$key|${hash(stroke.toJson().toString())}")
            val patch = synchronized(cache) { cache[key] }
                ?: makePatch(stroke, strokes.subList(0, index), output, width, height, engine)
                    ?.also { synchronized(cache) { cache[key] = it } }
            patch?.drawOnto(output, width, height)
        }
        return output
    }

    /** Forgets the filled areas (tests). */
    fun clearCache() = synchronized(cache) { cache.clear() }

    /** A filled area: the engine's square for [window], with how much of it is blended in. */
    class Patch(val window: PixelWindow, val side: Int, val colors: IntArray, val alpha: FloatArray) {
        /** Blends the patch over [pixels] of a picture of [width] × [height]. */
        fun drawOnto(pixels: IntArray, width: Int, height: Int) {
            val sx = side.toDouble() / window.width
            val sy = side.toDouble() / window.height
            for (y in max(0, window.top) until min(height, window.bottom)) {
                val fy = ((y + HALF - window.top) * sy - HALF).coerceIn(0.0, side - 1.0)
                for (x in max(0, window.left) until min(width, window.right)) {
                    val fx = ((x + HALF - window.left) * sx - HALF).coerceIn(0.0, side - 1.0)
                    val a = Pixels.sample(alpha, side, fx, fy)
                    if (a <= 0f) continue
                    val index = y * width + x
                    pixels[index] = Pixels.blend(pixels[index], Pixels.sample(colors, side, side, fx, fy), a)
                }
            }
        }
    }

    /**
     * The window a stroke of [bounds] (pixels) is filled in: the stroke with room around it, at least [side] pixels
     * when the picture is that large, and inside the picture of [width] × [height].
     */
    fun window(bounds: FractionRect, width: Int, height: Int, side: Int): PixelWindow {
        val wanted = max(max(bounds.width, bounds.height) * CONTEXT, side.toDouble())
        val w = min(wanted, width.toDouble())
        val h = min(wanted, height.toDouble())
        val x = min(max((bounds.left + bounds.right) / 2 - w / 2, 0.0), width - w)
        val y = min(max((bounds.top + bounds.bottom) / 2 - h / 2, 0.0), height - h)
        val left = floor(x).toInt().coerceAtLeast(0)
        val top = floor(y).toInt().coerceAtLeast(0)
        val right = ceil(x + w).toInt().coerceAtMost(width)
        val bottom = ceil(y + h).toInt().coerceAtMost(height)
        return PixelWindow(left, top, right - left, bottom - top)
    }

    /** The stroke's grown bounds in pixels of a picture of [width] × [height], on the picture; null when off it. */
    fun pixelBounds(stroke: RetouchStroke, width: Int, height: Int): FractionRect? {
        val bounds = stroke.bounds(width.toDouble(), height.toDouble()) ?: return null
        val rect = FractionRect(
            max(0.0, bounds.left * width),
            max(0.0, bounds.top * height),
            min(width.toDouble(), bounds.right * width),
            min(height.toDouble(), bounds.bottom * height),
        )
        return rect.takeIf { it.width > 0 && it.height > 0 }
    }

    /**
     * [stroke] filled in on [pixels]; earlier strokes that touch it are filled again with it (a person and then their
     * reflection are one hole, so the first fill's guess at the edge does not stay).
     */
    @Suppress("LongParameterList", "ReturnCount")
    fun makePatch(
        stroke: RetouchStroke,
        earlier: List<RetouchStroke>,
        pixels: IntArray,
        width: Int,
        height: Int,
        engine: InpaintingEngine,
    ): Patch? {
        val own = pixelBounds(stroke, width, height) ?: return null
        val near = FractionRect(
            own.left - own.width / NEAR - NEAR_PIXELS,
            own.top - own.height / NEAR - NEAR_PIXELS,
            own.right + own.width / NEAR + NEAR_PIXELS,
            own.bottom + own.height / NEAR + NEAR_PIXELS,
        )
        val touching = earlier.filter { other ->
            pixelBounds(other, width, height)?.let { it.intersects(near) } == true
        }
        val bounds = touching.fold(own) { union, other ->
            pixelBounds(other, width, height)?.let { union.union(it) }
                ?: union
        }
        val side = engine.side
        val window = window(bounds, width, height, side)
        if (window.width < 2 || window.height < 2) return null
        val holes = mask(touching + stroke, width, height, window, side)
        if (holes.none { it != 0.toByte() }) return null
        val picture = Pixels.resample(pixels, width, height, window, side)
        val filled = engine.fill(picture, holes)
        return Patch(window, side, filled, edge(holes, side))
    }

    /** The strokes as one side × side mask of [window], each grown (EDIT-FORMAT §4.9). */
    fun mask(strokes: List<RetouchStroke>, width: Int, height: Int, window: PixelWindow, side: Int): ByteArray {
        val combined = ByteArray(side * side)
        val sx = side.toDouble() / window.width
        val sy = side.toDouble() / window.height
        val short = min(width, height).toDouble()
        for (stroke in strokes) {
            val drawn = BooleanArray(side * side)
            var growth = MINIMUM_GROWTH
            when (stroke) {
                is RetouchStroke.Brush -> drawBrush(stroke, drawn, width, height, window, side)

                is RetouchStroke.Area -> {
                    drawArea(stroke, drawn, width, height, window, side)
                    growth = max(growth, stroke.grow * short * (sx + sy) / 2)
                }
            }
            val distances = Distance.squared(drawn, side)
            val reach = growth * growth
            for (i in combined.indices) if (distances[i] <= reach) combined[i] = ON
        }
        return combined
    }

    /** A line through the brush's points, its radius wide on each side, in the square of [window]. */
    @Suppress("LongParameterList", "NestedBlockDepth")
    private fun drawBrush(
        brush: RetouchStroke.Brush,
        drawn: BooleanArray,
        width: Int,
        height: Int,
        window: PixelWindow,
        side: Int,
    ) {
        val radius = brush.radius * min(width, height)
        val sx = side.toDouble() / window.width
        val sy = side.toDouble() / window.height
        val points = brush.points.map { it.x * width to it.y * height }
        val segments = if (points.size == 1) listOf(points[0] to points[0]) else points.zipWithNext()
        for ((from, to) in segments) {
            val left = ((min(from.first, to.first) - radius - window.left) * sx).toInt().coerceIn(0, side)
            val right = ceil((max(from.first, to.first) + radius - window.left) * sx).toInt().coerceIn(0, side)
            val top = ((min(from.second, to.second) - radius - window.top) * sy).toInt().coerceIn(0, side)
            val bottom = ceil((max(from.second, to.second) + radius - window.top) * sy).toInt().coerceIn(0, side)
            for (j in top until bottom) {
                val y = window.top + (j + HALF) / sy
                for (i in left until right) {
                    val x = window.left + (i + HALF) / sx
                    if (segmentDistance(x, y, from, to) <= radius) drawn[j * side + i] = true
                }
            }
        }
    }

    /** The area's cells, scaled up smoothly to the picture and cut at half, in the square of [window]. */
    @Suppress("LongParameterList")
    private fun drawArea(
        area: RetouchStroke.Area,
        drawn: BooleanArray,
        width: Int,
        height: Int,
        window: PixelWindow,
        side: Int,
    ) {
        val cells = area.cells ?: return
        val values = FloatArray(cells.size) { if (cells[it].toInt() != 0) 1f else 0f }
        val sx = side.toDouble() / window.width
        val sy = side.toDouble() / window.height
        for (j in 0 until side) {
            val y = window.top + (j + HALF) / sy
            val cy = (y / height * area.height - HALF).coerceIn(0.0, area.height - 1.0)
            for (i in 0 until side) {
                val x = window.left + (i + HALF) / sx
                val cx = (x / width * area.width - HALF).coerceIn(0.0, area.width - 1.0)
                if (Pixels.sample(values, area.width, area.height, cx, cy) >= HALF) drawn[j * side + i] = true
            }
        }
    }

    private fun segmentDistance(x: Double, y: Double, from: Pair<Double, Double>, to: Pair<Double, Double>): Double {
        val dx = to.first - from.first
        val dy = to.second - from.second
        val length = dx * dx + dy * dy
        val t = if (length ==
            0.0
        ) {
            0.0
        } else {
            (((x - from.first) * dx + (y - from.second) * dy) / length).coerceIn(0.0, 1.0)
        }
        val px = from.first + t * dx - x
        val py = from.second + t * dy - y
        return sqrt(px * px + py * py)
    }

    /** How much of the filled square is blended in: the holes grown a little, with a soft edge. */
    private fun edge(holes: ByteArray, side: Int): FloatArray {
        val grown = Distance.squared(BooleanArray(holes.size) { holes[it] != 0.toByte() }, side)
        val reach = EDGE_GROWTH * EDGE_GROWTH
        val alpha = FloatArray(holes.size) { if (grown[it] <= reach) 1f else 0f }
        return blur(alpha, side, EDGE_SIGMA)
    }

    /** A Gaussian blur of a side × side field, the edges continued. */
    private fun blur(field: FloatArray, side: Int, sigma: Double): FloatArray {
        val radius = ceil(sigma * SIGMAS).toInt()
        val kernel =
            FloatArray(2 * radius + 1) { exp(-((it - radius) * (it - radius)) / (2 * sigma * sigma)).toFloat() }
        val total = kernel.sum()
        for (i in kernel.indices) kernel[i] /= total
        val across = FloatArray(field.size)
        for (y in 0 until side) {
            for (x in 0 until side) {
                var sum = 0f
                for (k in kernel.indices) sum += kernel[k] * field[y * side + (x + k - radius).coerceIn(0, side - 1)]
                across[y * side + x] = sum
            }
        }
        val result = FloatArray(field.size)
        for (y in 0 until side) {
            for (x in 0 until side) {
                var sum = 0f
                for (k in kernel.indices) sum += kernel[k] * across[(y + k - radius).coerceIn(0, side - 1) * side + x]
                result[y * side + x] = sum
            }
        }
        return result
    }

    /** A short fingerprint of a picture: its size and 8 × 8 samples (as iOS). */
    fun fingerprint(pixels: IntArray, width: Int, height: Int): String {
        val samples = StringBuilder("${width}x$height|")
        for (j in 0 until FINGERPRINT) {
            val y = ((j + HALF) * height / FINGERPRINT).toInt().coerceIn(0, height - 1)
            for (i in 0 until FINGERPRINT) {
                val x = ((i + HALF) * width / FINGERPRINT).toInt().coerceIn(0, width - 1)
                samples.append(Integer.toHexString(pixels[y * width + x])).append(',')
            }
        }
        return hash(samples.toString())
    }

    private fun hash(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        .take(HASH_BYTES).joinToString("") { "%02x".format(it) }

    private fun FractionRect.intersects(other: FractionRect) =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom

    private fun FractionRect.union(other: FractionRect) = FractionRect(
        min(left, other.left),
        min(top, other.top),
        max(right, other.right),
        max(bottom, other.bottom),
    )

    /** Rounds a channel value to a byte. */
    internal fun channel(value: Float): Int = value.roundToInt().coerceIn(0, Pixels.BYTE)
}

/**
 * The Erase tool's fill (as iOS `DiffusionFill`): the surroundings pulled smoothly into the hole ("push–pull" over an
 * image pyramid). Good for spots, dust and small things on even backgrounds; it invents no detail, so large objects on
 * busy backgrounds leave a soft patch.
 */
class DiffusionFill(override val side: Int = SIDE) : InpaintingEngine {
    override val identifier: String = "diffusion-1"

    private class Level(val weights: FloatArray, val colors: FloatArray, val size: Int)

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth", "LongMethod") // the pyramid, as iOS
    override fun fill(pixels: IntArray, holes: ByteArray): IntArray {
        val n = side
        // Level 0: colours weighted by "known" (1 outside the holes, 0 inside).
        val weights = FloatArray(n * n)
        val colors = FloatArray(n * n * RGB)
        for (index in 0 until n * n) {
            if (holes[index] != 0.toByte()) continue
            weights[index] = 1f
            for (channel in 0 until RGB) colors[index * RGB + channel] = Pixels.channelOf(pixels[index], channel)
        }
        // Push: sums of 2 × 2 blocks up to one pixel.
        val levels = mutableListOf(Level(weights, colors, n))
        while (levels.last().size > 1) {
            val last = levels.last()
            val size = (last.size + 1) / 2
            val w = FloatArray(size * size)
            val c = FloatArray(size * size * RGB)
            for (y in 0 until last.size) {
                for (x in 0 until last.size) {
                    val from = y * last.size + x
                    val to = (y / 2) * size + x / 2
                    w[to] += last.weights[from]
                    for (channel in 0 until RGB) c[to * RGB + channel] += last.colors[from * RGB + channel]
                }
            }
            levels += Level(w, c, size)
        }
        // Pull: each level's known colour where it has one, the coarser level's (smoothly scaled) elsewhere.
        var coarse = FloatArray(RGB)
        var coarseSize = 1
        val up = FloatArray(RGB)
        for (level in levels.asReversed()) {
            val result = FloatArray(level.size * level.size * RGB)
            for (y in 0 until level.size) {
                for (x in 0 until level.size) {
                    val index = y * level.size + x
                    val weight = level.weights[index]
                    val confidence = min(1f, weight)
                    Pixels.sampleRgb(coarse, coarseSize, (x + HALF) / 2 - HALF, (y + HALF) / 2 - HALF, up)
                    for (channel in 0 until RGB) {
                        val own = if (weight > 0) level.colors[index * RGB + channel] / weight else 0f
                        result[index * RGB + channel] = confidence * own + (1 - confidence) * up[channel]
                    }
                }
            }
            coarse = result
            coarseSize = level.size
        }
        val output = pixels.copyOf()
        for (index in 0 until n * n) {
            if (holes[index] == 0.toByte()) continue
            output[index] = Pixels.argb(
                Inpainting.channel(coarse[index * RGB]),
                Inpainting.channel(coarse[index * RGB + 1]),
                Inpainting.channel(coarse[index * RGB + 2]),
            )
        }
        return output
    }

    companion object {
        /** The side of the windows it fills, as iOS. */
        const val SIDE = 512
        private const val RGB = 3
        private const val HALF = 0.5f
    }
}

/** Squared Euclidean distances to the nearest set cell of a square grid (Felzenszwalb and Huttenlocher). */
internal object Distance {
    private const val FAR = 1e12f

    fun squared(set: BooleanArray, side: Int): FloatArray {
        val field = FloatArray(set.size) { if (set[it]) 0f else FAR }
        val line = FloatArray(side)
        val out = FloatArray(side)
        val hull = IntArray(side)
        val bounds = FloatArray(side + 1)
        for (x in 0 until side) {
            for (y in 0 until side) line[y] = field[y * side + x]
            transform(line, side, out, hull, bounds)
            for (y in 0 until side) field[y * side + x] = out[y]
        }
        for (y in 0 until side) {
            System.arraycopy(field, y * side, line, 0, side)
            transform(line, side, out, hull, bounds)
            System.arraycopy(out, 0, field, y * side, side)
        }
        return field
    }

    /** The 1D squared distance transform of [f] into [d] ([v] and [z] are the lower envelope's work arrays). */
    private fun transform(f: FloatArray, n: Int, d: FloatArray, v: IntArray, z: FloatArray) {
        fun meet(q: Int, p: Int): Float = ((f[q] + q * q) - (f[p] + p * p)) / (2f * q - 2f * p)
        var k = 0
        v[0] = 0
        z[0] = Float.NEGATIVE_INFINITY
        z[1] = Float.POSITIVE_INFINITY
        for (q in 1 until n) {
            var s = meet(q, v[k])
            while (s <= z[k]) {
                k--
                s = meet(q, v[k])
            }
            k++
            v[k] = q
            z[k] = s
            z[k + 1] = Float.POSITIVE_INFINITY
        }
        k = 0
        for (q in 0 until n) {
            while (z[k + 1] < q) k++
            val p = v[k]
            d[q] = (q - p).toFloat() * (q - p) + f[p]
        }
    }
}

/** ARGB pixels: channels, sampling and blending. */
internal object Pixels {
    const val BYTE = 0xFF
    private const val ALPHA = 24
    private const val RED = 16
    private const val GREEN = 8
    private const val OPAQUE = 0xFF shl ALPHA
    private const val HALF = 0.5

    fun channelOf(pixel: Int, channel: Int): Float = when (channel) {
        0 -> (pixel shr RED and BYTE).toFloat()
        1 -> (pixel shr GREEN and BYTE).toFloat()
        else -> (pixel and BYTE).toFloat()
    }

    fun argb(red: Int, green: Int, blue: Int): Int = OPAQUE or (red shl RED) or (green shl GREEN) or blue

    /** [over] blended over [under] by [alpha]; [under]'s alpha stays. */
    fun blend(under: Int, over: Int, alpha: Float): Int {
        val a = alpha.coerceIn(0f, 1f)
        fun mix(shift: Int): Int {
            val bottom = under shr shift and BYTE
            val top = over shr shift and BYTE
            return Inpainting.channel(top * a + bottom * (1 - a))
        }
        return (under and OPAQUE) or (mix(RED) shl RED) or (mix(GREEN) shl GREEN) or mix(0)
    }

    /** Bilinear sample of a [width] × [height] field at ([x], [y]) (pixel indices, clamped). */
    fun sample(values: FloatArray, width: Int, height: Int, x: Double, y: Double): Float {
        val x0 = floor(x).toInt().coerceIn(0, width - 1)
        val y0 = floor(y).toInt().coerceIn(0, height - 1)
        val x1 = min(width - 1, x0 + 1)
        val y1 = min(height - 1, y0 + 1)
        val tx = (x - x0).toFloat().coerceIn(0f, 1f)
        val ty = (y - y0).toFloat().coerceIn(0f, 1f)
        val top = values[y0 * width + x0] * (1 - tx) + values[y0 * width + x1] * tx
        val bottom = values[y1 * width + x0] * (1 - tx) + values[y1 * width + x1] * tx
        return top * (1 - ty) + bottom * ty
    }

    fun sample(values: FloatArray, side: Int, x: Double, y: Double): Float = sample(values, side, side, x, y)

    /** Bilinear sample of ARGB pixels, opaque. */
    fun sample(pixels: IntArray, width: Int, height: Int, x: Double, y: Double): Int {
        val x0 = floor(x).toInt().coerceIn(0, width - 1)
        val y0 = floor(y).toInt().coerceIn(0, height - 1)
        val x1 = min(width - 1, x0 + 1)
        val y1 = min(height - 1, y0 + 1)
        val tx = (x - x0).toFloat().coerceIn(0f, 1f)
        val ty = (y - y0).toFloat().coerceIn(0f, 1f)
        fun channel(shift: Int): Int {
            fun at(px: Int, py: Int) = (pixels[py * width + px] shr shift and BYTE).toFloat()
            val top = at(x0, y0) * (1 - tx) + at(x1, y0) * tx
            val bottom = at(x0, y1) * (1 - tx) + at(x1, y1) * tx
            return Inpainting.channel(top * (1 - ty) + bottom * ty)
        }
        return argb(channel(RED), channel(GREEN), channel(0))
    }

    /** Bilinear sample of an RGB float image of [size] × [size], clamped at the edges (as iOS). */
    fun sampleRgb(image: FloatArray, size: Int, x: Float, y: Float, out: FloatArray) {
        val fx = min((size - 1).toFloat(), max(0f, x))
        val fy = min((size - 1).toFloat(), max(0f, y))
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(size - 1, x0 + 1)
        val y1 = min(size - 1, y0 + 1)
        val tx = fx - x0
        val ty = fy - y0
        for (channel in out.indices) {
            val rgb = out.size
            val a = image[(y0 * size + x0) * rgb + channel] * (1 - tx) + image[(y0 * size + x1) * rgb + channel] * tx
            val b = image[(y1 * size + x0) * rgb + channel] * (1 - tx) + image[(y1 * size + x1) * rgb + channel] * tx
            out[channel] = a * (1 - ty) + b * ty
        }
    }

    /**
     * [window] of a picture as a [side] × [side] square: the average of the pixels each square pixel covers when the
     * window is larger, bilinear when it is smaller.
     */
    fun resample(pixels: IntArray, width: Int, height: Int, window: PixelWindow, side: Int): IntArray {
        val result = IntArray(side * side)
        val sx = window.width.toDouble() / side
        val sy = window.height.toDouble() / side
        if (sx <= 1 && sy <= 1) {
            for (j in 0 until side) {
                val y = window.top + (j + HALF) * sy - HALF
                for (i in 0 until side) {
                    result[j * side + i] = sample(pixels, width, height, window.left + (i + HALF) * sx - HALF, y)
                }
            }
            return result
        }
        val columns = IntArray(side + 1) { (window.left + it * sx).toInt().coerceIn(0, width) }
        val rows = IntArray(side + 1) { (window.top + it * sy).toInt().coerceIn(0, height) }
        for (j in 0 until side) {
            val top = rows[j]
            val bottom = max(rows[j + 1], top + 1).coerceAtMost(height)
            for (i in 0 until side) {
                val left = columns[i]
                val right = max(columns[i + 1], left + 1).coerceAtMost(width)
                result[j * side + i] = average(pixels, width, left, top, right, bottom)
            }
        }
        return result
    }

    @Suppress("LongParameterList")
    private fun average(pixels: IntArray, width: Int, left: Int, top: Int, right: Int, bottom: Int): Int {
        var red = 0L
        var green = 0L
        var blue = 0L
        var count = 0
        for (y in top until bottom) {
            for (x in left until right) {
                val pixel = pixels[y * width + x]
                red += pixel shr RED and BYTE
                green += pixel shr GREEN and BYTE
                blue += pixel and BYTE
                count++
            }
        }
        if (count == 0) return OPAQUE
        return argb((red / count).toInt(), (green / count).toInt(), (blue / count).toInt())
    }
}
