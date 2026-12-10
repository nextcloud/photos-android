/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wear.tile

import android.content.Context
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import com.nextcloud.photos.wear.R
import com.nextcloud.photos.wear.WatchActivity
import com.nextcloud.photos.wear.WatchContent

/** The tile's layout: the photo filling the round screen with its title and place on a shade, else a message. */
object PhotoTileLayout {
    const val PHOTO_ID = "photo"

    /** Enough for the largest round watch screens (about 480 px). */
    const val PHOTO_PIXELS = 480

    private const val TITLE_SP = 16f
    private const val PLACE_SP = 13f
    private const val MESSAGE_SP = 14f
    private const val BOTTOM_PADDING_DP = 28f
    private const val SIDE_PADDING_DP = 24f
    private const val CAPTION_CORNER_DP = 12f
    private const val CAPTION_PADDING_DP = 6f
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val SHADE = 0x99000000.toInt()

    fun layout(context: Context, content: WatchContent): LayoutElementBuilders.LayoutElement {
        val inner = when (content) {
            is WatchContent.Photo -> photo(content)

            WatchContent.Locked -> message(context.getString(R.string.locked))

            WatchContent.Empty -> message(context.getString(R.string.empty_message))

            is WatchContent.OpenPhone -> message(
                context.getString(if (content.signedOut) R.string.signed_out_message else R.string.no_digest_message),
            )
        }
        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setClickable(openApp(context))
                    .setSemantics(
                        ModifiersBuilders.Semantics.Builder()
                            .setContentDescription(context.getString(R.string.tile_description))
                            .build(),
                    )
                    .build(),
            )
            .addContent(inner)
            .build()
    }

    // The photo is a resource of onTileResourcesRequest: the layout-scoped resources of tiles 1.6 need a scope that
    // only the renderer's newer versions give.
    @Suppress("DEPRECATION")
    private fun photo(content: WatchContent.Photo): LayoutElementBuilders.LayoutElement {
        val image = LayoutElementBuilders.Image.Builder()
            .setResourceId(PHOTO_ID)
            .setWidth(expand())
            .setHeight(expand())
            .setContentScaleMode(LayoutElementBuilders.CONTENT_SCALE_MODE_CROP)
            .build()
        val caption = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(argb(SHADE))
                            .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(CAPTION_CORNER_DP)).build())
                            .build(),
                    )
                    .setPadding(ModifiersBuilders.Padding.Builder().setAll(dp(CAPTION_PADDING_DP)).build())
                    .build(),
            )
            .addContent(text(content.title, TITLE_SP, bold = true))
            .apply { content.place?.let { addContent(text(it, PLACE_SP, bold = false)) } }
            .build()
        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_BOTTOM)
            .addContent(image)
            .addContent(
                LayoutElementBuilders.Box.Builder()
                    .setModifiers(
                        ModifiersBuilders.Modifiers.Builder()
                            .setPadding(
                                ModifiersBuilders.Padding.Builder()
                                    .setBottom(dp(BOTTOM_PADDING_DP))
                                    .setStart(dp(SIDE_PADDING_DP))
                                    .setEnd(dp(SIDE_PADDING_DP))
                                    .build(),
                            )
                            .build(),
                    )
                    .addContent(caption)
                    .build(),
            )
            .build()
    }

    private fun message(text: String): LayoutElementBuilders.LayoutElement = LayoutElementBuilders.Box.Builder()
        .setWidth(expand())
        .setHeight(expand())
        .setModifiers(
            ModifiersBuilders.Modifiers.Builder()
                .setPadding(ModifiersBuilders.Padding.Builder().setAll(dp(SIDE_PADDING_DP)).build())
                .build(),
        )
        .addContent(text(text, MESSAGE_SP, bold = false, maxLines = MESSAGE_LINES))
        .build()

    private fun text(text: String, size: Float, bold: Boolean, maxLines: Int = 1) = LayoutElementBuilders.Text.Builder()
        .setText(text)
        .setMaxLines(maxLines)
        .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE)
        .setMultilineAlignment(LayoutElementBuilders.TEXT_ALIGN_CENTER)
        .setFontStyle(
            LayoutElementBuilders.FontStyle.Builder()
                .setSize(sp(size))
                .setColor(argb(WHITE))
                .setWeight(
                    if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD else LayoutElementBuilders.FONT_WEIGHT_NORMAL,
                )
                .build(),
        )
        .build()

    private fun openApp(context: Context) = ModifiersBuilders.Clickable.Builder()
        .setId(OPEN_APP)
        .setOnClick(
            ActionBuilders.LaunchAction.Builder()
                .setAndroidActivity(
                    ActionBuilders.AndroidActivity.Builder()
                        .setPackageName(context.packageName)
                        .setClassName(WatchActivity::class.java.name)
                        .build(),
                )
                .build(),
        )
        .build()

    private const val OPEN_APP = "open"
    private const val MESSAGE_LINES = 4
}
