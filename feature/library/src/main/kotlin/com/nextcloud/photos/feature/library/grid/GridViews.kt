/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.DeviceBackup
import com.nextcloud.photos.feature.library.R

/** Colours from the Compose theme, handed to the Views of the grid. */
data class GridColors(val placeholder: Int, val headerText: Int, val background: Int, val selection: Int)

/**
 * A square tile: the photo plus badges for video (with its duration), Live/motion photo, available offline,
 * favourite (SPEC §6.4) and not backed up (§7.18.7).
 * With a mouse it lifts under the pointer and shows its check, which selects it (SPEC §6.6, as iOS `GridHoverLift`);
 * the keyboard cursor is a ring around it.
 */
@SuppressLint("ViewConstructor")
class TileView(context: Context, colors: GridColors) : FrameLayout(context) {
    val image = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        setBackgroundColor(colors.placeholder)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val selectionOverlay = View(context).apply {
        setBackgroundColor(colors.selection and SELECTION_ALPHA_MASK)
        visibility = GONE
    }
    internal val check = ImageView(context).apply {
        setImageResource(R.drawable.ic_tile_check)
        val size = dp(CHECK_DP)
        layoutParams =
            LayoutParams(size, size, Gravity.TOP or Gravity.START).apply {
                setMargins(dp(BADGE_MARGIN_DP), dp(BADGE_MARGIN_DP), 0, 0)
            }
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnClickListener { onCheckClick?.invoke() }
    }
    private val cursorRing = GradientDrawable().apply {
        setStroke(dp(CURSOR_DP), colors.selection)
        setColor(Color.TRANSPARENT)
    }
    private var selectionMode = false

    /** The check was clicked (shown in selection mode and under the pointer). */
    var onCheckClick: (() -> Unit)? = null

    /** The keyboard cursor is on this tile. */
    var hasCursor: Boolean = false
        set(value) {
            field = value
            foreground = if (value) cursorRing else null
        }
    private val kindIcon = ImageView(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(BADGE_DP), dp(BADGE_DP))
        setColorFilter(Color.WHITE)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val durationText = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, DURATION_SP)
        paint.isFakeBoldText = true
        includeFontPadding = false
        setPadding(dp(DURATION_GAP_DP), 0, 0, 0)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Video: camera glyph and duration on a dark capsule (as iOS §17.2); Live/motion photo: the glyph alone. */
    private val kindBadge = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams =
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
                .apply { setMargins(dp(BADGE_MARGIN_DP), 0, dp(BADGE_MARGIN_DP), dp(BADGE_MARGIN_DP)) }
        elevation = dp(1).toFloat()
        addView(kindIcon)
        addView(durationText)
        visibility = GONE
    }
    private val capsule = GradientDrawable().apply {
        cornerRadius = dp(CAPSULE_RADIUS_DP).toFloat()
        setColor(CAPSULE_COLOR)
    }
    private var duration: String? = null

    /** Number of copies in a stack (TL-6). */
    private val stackBadge = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, STACK_SP)
        paint.isFakeBoldText = true
        setShadowLayer(STACK_SHADOW_RADIUS, 0f, 0f, Color.BLACK)
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END)
            .apply { setMargins(0, dp(BADGE_MARGIN_DP), dp(BADGE_MARGIN_DP), 0) }
        visibility = GONE
    }
    private val favoriteBadge = endBadge(R.drawable.ic_tile_favorite)

    /** The flag and stars of a rated or flagged photo, top start (SPEC §7.8, as iOS `CullingBadgeView`). */
    private val cullingFlag = ImageView(context).apply {
        val size = dp(CULLING_FLAG_DP)
        layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = dp(BADGE_GAP_DP) }
        elevation = dp(1).toFloat()
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = GONE
    }
    private val cullingStars = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, STARS_SP)
        paint.isFakeBoldText = true
        includeFontPadding = false
        setShadowLayer(STACK_SHADOW_RADIUS, 0f, 0f, Color.BLACK)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = GONE
    }
    private val cullingBadge = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START)
            .apply { setMargins(dp(BADGE_MARGIN_DP), dp(BADGE_MARGIN_DP), 0, 0) }
        addView(cullingFlag)
        addView(cullingStars)
        visibility = GONE
    }
    private var stars = 0

    /** A device photo that is not backed up yet (SPEC §7.18.7), top end on a dark disc; device photos have no stack. */
    private val deviceBadge = ImageView(context).apply {
        val size = dp(DEVICE_BADGE_DP)
        layoutParams = LayoutParams(size, size, Gravity.TOP or Gravity.END)
            .apply { setMargins(0, dp(BADGE_MARGIN_DP), dp(BADGE_MARGIN_DP), 0) }
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(CAPSULE_COLOR)
        }
        val padding = dp(DEVICE_BADGE_PADDING_DP)
        setPadding(padding, padding, padding, padding)
        setColorFilter(Color.WHITE)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = GONE
    }

    /** In a partner's folder (SH-8), left of the offline badge and the favourite heart. */
    private val partnerBadge = endBadge(R.drawable.ic_tile_partner)

    /** A copy is on the device (SPEC §6.4, §7.19), left of the favourite heart. */
    private val offlineBadge = endBadge(R.drawable.ic_tile_offline)
    private val endBadges = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams =
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END)
                .apply { setMargins(dp(BADGE_MARGIN_DP), 0, dp(BADGE_MARGIN_DP), dp(BADGE_MARGIN_DP)) }
        addView(partnerBadge)
        addView(offlineBadge)
        addView(favoriteBadge)
    }

    init {
        addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(selectionOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(kindBadge)
        addView(endBadges)
        addView(stackBadge)
        addView(deviceBadge)
        addView(cullingBadge)
        addView(check)
        isFocusable = true
        outlineProvider = ViewOutlineProvider.BOUNDS
    }

    /** Selection mode shows an empty or filled check on every tile; selected tiles are tinted and shrink a little. */
    fun bindSelection(selectionMode: Boolean, selected: Boolean) {
        this.selectionMode = selectionMode
        check.visibility = if (selectionMode || isHovered) VISIBLE else GONE
        placeCullingBadge()
        check.alpha = if (selected) 1f else UNSELECTED_CHECK_ALPHA
        selectionOverlay.visibility = if (selected) VISIBLE else GONE
        val scale = if (selected) SELECTED_SCALE else 1f
        image.scaleX = scale
        image.scaleY = scale
        isSelected = selected
    }

    override fun onHoverChanged(hovered: Boolean) {
        super.onHoverChanged(hovered)
        check.visibility = if (selectionMode || hovered) VISIBLE else GONE
        placeCullingBadge()
        val scale = if (hovered) HOVER_SCALE else 1f
        animate()
            .scaleX(scale)
            .scaleY(scale)
            .translationZ(if (hovered) dp(HOVER_LIFT_DP).toFloat() else 0f)
            .setDuration(if (hovered) HOVER_IN_MS else HOVER_OUT_MS)
            .start()
    }

    /** A recycled tile starts flat, whatever the pointer did before. */
    fun resetHover() {
        animate().cancel()
        scaleX = 1f
        scaleY = 1f
        translationZ = 0f
        isHovered = false
        check.visibility = if (selectionMode) VISIBLE else GONE
        placeCullingBadge()
    }

    /**
     * The photo's rating and flag (SPEC §7.8): a yellow flag for a pick, a cross for a rejected photo, which is also
     * dimmed (as in Lightroom: what is left to look at stands out), and the stars where the tile has room for them.
     */
    fun bindCulling(rating: Int, flag: CullingFlag) {
        stars = rating
        when (flag) {
            CullingFlag.PICK -> {
                cullingFlag.setImageResource(R.drawable.ic_tile_pick)
                cullingFlag.setColorFilter(CULLING_YELLOW_ARGB)
            }

            CullingFlag.REJECT -> {
                cullingFlag.setImageResource(R.drawable.ic_tile_reject)
                cullingFlag.setColorFilter(Color.WHITE)
            }

            CullingFlag.NONE -> Unit
        }
        cullingFlag.visibility = if (flag != CullingFlag.NONE) VISIBLE else GONE
        image.imageAlpha = if (flag == CullingFlag.REJECT) REJECTED_ALPHA else OPAQUE
        showStars()
    }

    /** Stars only on tiles of at least 56 dp; smaller ones keep the flag (as iOS). */
    private fun showStars() {
        val text = STAR.repeat(stars).takeIf { stars > 0 && (width == 0 || width >= dp(STARS_MIN_TILE_DP)) }
        cullingStars.text = text
        cullingStars.visibility = if (text != null) VISIBLE else GONE
        cullingBadge.visibility =
            if (cullingFlag.visibility == VISIBLE || text != null) VISIBLE else GONE
    }

    /** Beside the check while it shows, else in the corner. */
    private fun placeCullingBadge() {
        val params = cullingBadge.layoutParams as LayoutParams
        val start = dp(BADGE_MARGIN_DP) + if (check.visibility == VISIBLE) dp(CHECK_DP + BADGE_GAP_DP) else 0
        val top = dp(BADGE_MARGIN_DP) + if (check.visibility == VISIBLE) (dp(CHECK_DP) - dp(CULLING_FLAG_DP)) / 2 else 0
        if (params.marginStart == start && params.topMargin == top) return
        params.marginStart = start
        params.topMargin = top
        cullingBadge.layoutParams = params
    }

    /**
     * @param duration the video's duration as text ("0:42"), null while unknown or for photos
     * @param offline a copy is kept on the device (SPEC §7.19)
     * @param device a device photo's backup (SPEC §7.18.7), null for the server's files
     * @param partner in a partner's folder (SH-8)
     */
    @Suppress("LongParameterList")
    fun bindBadges(
        video: Boolean,
        live: Boolean,
        favorite: Boolean,
        stackSize: Int = 1,
        duration: String? = null,
        offline: Boolean = false,
        device: DeviceBackup? = null,
        partner: Boolean = false,
    ) {
        deviceBadge.visibility = if (device != null) VISIBLE else GONE
        deviceBadge.setImageResource(
            when (device) {
                DeviceBackup.UPLOADING -> R.drawable.ic_tile_backing_up
                DeviceBackup.FAILED -> R.drawable.ic_tile_backup_failed
                else -> R.drawable.ic_tile_not_backed_up
            },
        )
        stackBadge.visibility = if (stackSize > 1) VISIBLE else GONE
        stackBadge.text = stackSize.toString()
        kindBadge.visibility = if (video || live) VISIBLE else GONE
        kindIcon.setImageResource(if (video) R.drawable.ic_tile_video else R.drawable.ic_tile_live)
        this.duration = duration?.takeIf { video }
        showDuration()
        favoriteBadge.visibility = if (favorite) VISIBLE else GONE
        offlineBadge.visibility = if (offline) VISIBLE else GONE
        partnerBadge.visibility = if (partner) VISIBLE else GONE
    }

    /** The duration only fits on tiles of at least 64 dp; smaller ones keep the glyph (as iOS §17.2). */
    private fun showDuration() {
        val text = duration?.takeIf { width == 0 || width >= dp(DURATION_MIN_TILE_DP) }
        durationText.text = text
        durationText.visibility = if (text != null) VISIBLE else GONE
        kindBadge.background = if (text != null) capsule else null
        val padding = if (text != null) dp(CAPSULE_PADDING_DP) else 0
        kindBadge.setPadding(padding, padding / 2, padding + padding / 2, padding / 2)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (duration != null) post { showDuration() }
        if (stars > 0) post { showStars() }
    }

    private fun endBadge(icon: Int) = ImageView(context).apply {
        val size = dp(BADGE_DP)
        layoutParams = LinearLayout.LayoutParams(size, size).apply { marginStart = dp(BADGE_GAP_DP) }
        setImageResource(icon)
        setShadowLayer()
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = GONE
    }

    private fun ImageView.setShadowLayer() {
        elevation = dp(1).toFloat()
        setColorFilter(Color.WHITE)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
    }

    private companion object {
        const val BADGE_DP = 16
        const val DEVICE_BADGE_DP = 22
        const val DEVICE_BADGE_PADDING_DP = 3
        const val DURATION_SP = 11f
        const val DURATION_GAP_DP = 3
        const val DURATION_MIN_TILE_DP = 64
        const val CAPSULE_RADIUS_DP = 10
        const val CAPSULE_PADDING_DP = 4
        const val CAPSULE_COLOR = 0x73000000
        const val STACK_SP = 12f
        const val STACK_SHADOW_RADIUS = 4f
        const val CHECK_DP = 22
        const val BADGE_MARGIN_DP = 4
        const val BADGE_GAP_DP = 2
        const val SELECTED_SCALE = 0.88f
        const val UNSELECTED_CHECK_ALPHA = 0.6f
        const val SELECTION_ALPHA_MASK = 0x40FFFFFF
        const val CURSOR_DP = 3
        const val HOVER_SCALE = 1.04f
        const val HOVER_LIFT_DP = 6
        const val HOVER_IN_MS = 160L
        const val HOVER_OUT_MS = 240L
        const val CULLING_FLAG_DP = 13
        const val STARS_SP = 11f
        const val STARS_MIN_TILE_DP = 56
        const val REJECTED_ALPHA = 102
        const val OPAQUE = 255
        const val STAR = "★"
    }
}

/** The yellow of picks (core/ui `CullingYellow`). */
private const val CULLING_YELLOW_ARGB = 0xFFFFC107.toInt()

/** A day, month or year header across the full width. */
@SuppressLint("ViewConstructor")
class HeaderView(context: Context, colors: GridColors) : LinearLayout(context) {
    val title = TextView(context).apply {
        setTextColor(colors.headerText)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TITLE_SP)
        paint.isFakeBoldText = true
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(PADDING_DP), dp(TOP_PADDING_DP), dp(PADDING_DP), dp(BOTTOM_PADDING_DP))
        addView(title)
        accessibilityHeading()
    }

    private fun accessibilityHeading() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) isAccessibilityHeading = true
    }

    private companion object {
        const val TITLE_SP = 16f
        const val PADDING_DP = 16
        const val TOP_PADDING_DP = 20
        const val BOTTOM_PADDING_DP = 8
    }
}

internal fun View.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
