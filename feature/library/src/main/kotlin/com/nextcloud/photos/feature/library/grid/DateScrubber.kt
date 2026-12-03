/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo

/**
 * The date scrubber on the trailing edge (SPEC §6.4, as iOS): a thumb to drag through the whole library, a bubble with
 * the month under the thumb and year labels that fit. Appears while the grid scrolls and fades out after a while.
 */
@SuppressLint("ViewConstructor")
class DateScrubber(context: Context, private val colors: GridColors) : View(context) {

    /** Year labels: fraction of the list (0 = top) and text. */
    var years: List<Pair<Float, String>> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    /** Fraction of the list at the top of the screen. */
    var position: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    /** Text of the bubble while dragging, for example "March 2026". */
    var bubbleText: (Float) -> String = { "" }

    /** Called while the user drags, with the fraction of the list to show. */
    var onScrub: (Float) -> Unit = {}

    private var dragging = false
    private val density = resources.displayMetrics.density
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.selection }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colors.headerText
        textSize = LABEL_SP * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.RIGHT
    }
    private val labelBackground = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.background }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.selection }
    private val bubbleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colors.background
        textSize = BUBBLE_SP * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.RIGHT
    }
    private val rect = RectF()

    init {
        alpha = 0f
        contentDescription = ""
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    /** Shows the scrubber for a moment (called while the grid scrolls). */
    fun reveal() {
        animate().cancel()
        alpha = 1f
        if (!dragging) animate().alpha(0f).setStartDelay(HIDE_DELAY_MS).setDuration(FADE_MS).start()
    }

    private fun trackTop() = paddingTop + THUMB_HEIGHT_DP * density / 2

    private fun trackHeight() = height - paddingTop - paddingBottom - THUMB_HEIGHT_DP * density

    override fun onDraw(canvas: Canvas) {
        val right = width - EDGE_DP * density
        // Year labels that fit; the newest and the oldest always stay.
        var lastY = -Float.MAX_VALUE
        years.forEachIndexed { index, (fraction, text) ->
            val y = trackTop() + fraction * trackHeight()
            val keep = index == 0 || index == years.lastIndex || y - lastY > labelPaint.textSize * 2
            if (keep) {
                val textWidth = labelPaint.measureText(text)
                rect.set(
                    right - THUMB_WIDTH_DP * density - textWidth - 2 * PAD_DP * density,
                    y - labelPaint.textSize,
                    right - THUMB_WIDTH_DP * density,
                    y + PAD_DP * density,
                )
                canvas.drawRoundRect(rect, PAD_DP * density, PAD_DP * density, labelBackground)
                canvas.drawText(text, right - THUMB_WIDTH_DP * density - PAD_DP * density, y, labelPaint)
                lastY = y
            }
        }
        val thumbY = trackTop() + position * trackHeight()
        rect.set(
            right - THUMB_WIDTH_DP * density,
            thumbY - THUMB_HEIGHT_DP * density / 2,
            right,
            thumbY + THUMB_HEIGHT_DP * density / 2,
        )
        canvas.drawRoundRect(rect, THUMB_WIDTH_DP * density / 2, THUMB_WIDTH_DP * density / 2, thumbPaint)
        if (dragging) {
            val text = bubbleText(position)
            val textWidth = bubbleTextPaint.measureText(text)
            val bubbleRight = right - (THUMB_WIDTH_DP + BUBBLE_GAP_DP) * density
            rect.set(
                bubbleRight - textWidth - 2 * BUBBLE_PAD_DP * density,
                thumbY - BUBBLE_HEIGHT_DP * density / 2,
                bubbleRight,
                thumbY + BUBBLE_HEIGHT_DP * density / 2,
            )
            canvas.drawRoundRect(rect, BUBBLE_HEIGHT_DP * density / 2, BUBBLE_HEIGHT_DP * density / 2, bubblePaint)
            canvas.drawText(
                text,
                bubbleRight - BUBBLE_PAD_DP * density,
                thumbY + bubbleTextPaint.textSize / TEXT_BASELINE_DIVISOR,
                bubbleTextPaint,
            )
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val grabbable = alpha > 0f && event.x >= width - GRAB_WIDTH_DP * density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (!grabbable) return false else startDrag()

            MotionEvent.ACTION_MOVE -> if (!dragging) return false

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                reveal()
                invalidate()
                return true
            }
        }
        position = ((event.y - trackTop()) / trackHeight())
        onScrub(position)
        performHapticTick()
        return true
    }

    private var lastYearLabel: String? = null

    private fun performHapticTick() {
        val year = bubbleText(position).takeLast(YEAR_DIGITS)
        if (lastYearLabel != null &&
            year != lastYearLabel
        ) {
            performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        }
        lastYearLabel = year
    }

    private fun startDrag() {
        dragging = true
        animate().cancel()
        alpha = 1f
        parent.requestDisallowInterceptTouchEvent(true)
    }

    /** TalkBack: adjustable, a step per swipe. */
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.stateDescriptionCompat(bubbleText(position))
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: android.os.Bundle?): Boolean {
        val step = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> ACCESSIBILITY_STEP
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -ACCESSIBILITY_STEP
            else -> return super.performAccessibilityAction(action, arguments)
        }
        position += step
        onScrub(position)
        return true
    }

    private fun AccessibilityNodeInfo.stateDescriptionCompat(text: String) {
        if (android.os.Build.VERSION.SDK_INT >=
            android.os.Build.VERSION_CODES.R
        ) {
            stateDescription = text
        } else {
            contentDescription = text
        }
    }

    private companion object {
        const val THUMB_WIDTH_DP = 6f
        const val THUMB_HEIGHT_DP = 48f
        const val EDGE_DP = 4f
        const val PAD_DP = 4f
        const val GRAB_WIDTH_DP = 48f
        const val LABEL_SP = 12f
        const val BUBBLE_SP = 14f
        const val BUBBLE_HEIGHT_DP = 36f
        const val BUBBLE_PAD_DP = 12f
        const val BUBBLE_GAP_DP = 12f
        const val HIDE_DELAY_MS = 1500L
        const val FADE_MS = 300L
        const val YEAR_DIGITS = 4
        const val TEXT_BASELINE_DIVISOR = 3
        const val ACCESSIBILITY_STEP = 0.05f
    }
}
