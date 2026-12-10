/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wear.complication

import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PhotoImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import com.nextcloud.photos.wear.R
import com.nextcloud.photos.wear.WatchContent

/**
 * The "Photo of the day" complication's data for each type a watch face asks for (SPEC §10, as iOS's accessory
 * families): the photo large (rectangular) or small (circular), "3 yrs" with the photo as short text, and
 * "3 years ago · Lisbon" as long text. While app lock is on, a lock and "Locked"; before the first digest or without
 * an account, the app's symbol and what to do.
 */
object PhotoComplications {
    val TYPES = listOf(
        ComplicationType.PHOTO_IMAGE,
        ComplicationType.SMALL_IMAGE,
        ComplicationType.SHORT_TEXT,
        ComplicationType.LONG_TEXT,
    )

    /** What one complication shows: the photo (only for a photo of the day), texts and the symbol without photo. */
    private class Parts(
        val photo: Icon?,
        val label: String,
        val long: String,
        val description: ComplicationText,
        val symbol: Icon,
    )

    /**
     * @param photo the photo of the day decoded for [type], null when there is none
     * @param tap opens the watch app
     */
    fun data(
        context: Context,
        type: ComplicationType,
        content: WatchContent,
        photo: Icon?,
        tap: PendingIntent?,
    ): ComplicationData {
        val parts = parts(context, content, photo)
        return when (type) {
            ComplicationType.PHOTO_IMAGE -> parts.photo?.let {
                PhotoImageComplicationData.Builder(it, parts.description).setTapAction(tap).build()
            }

            ComplicationType.SMALL_IMAGE -> {
                // The photo, else the lock or the app's symbol.
                val small = parts.photo?.let { SmallImage.Builder(it, SmallImageType.PHOTO).build() }
                    ?: SmallImage.Builder(parts.symbol, SmallImageType.ICON).build()
                SmallImageComplicationData.Builder(small, parts.description).setTapAction(tap).build()
            }

            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text(parts.label), parts.description)
                .apply {
                    val image = smallPhoto(parts)
                    if (image != null) setSmallImage(image) else setMonochromaticImage(monochrome(parts))
                }
                .setTapAction(tap)
                .build()

            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(text(parts.long), parts.description)
                .apply {
                    val image = smallPhoto(parts)
                    if (image != null) setSmallImage(image) else setMonochromaticImage(monochrome(parts))
                }
                .setTapAction(tap)
                .build()

            else -> null
        } ?: NoDataComplicationData()
    }

    private fun parts(context: Context, content: WatchContent, photo: Icon?): Parts {
        val symbol = Icon.createWithResource(
            context,
            if (content == WatchContent.Locked) R.drawable.ic_complication_lock else R.drawable.ic_complication_photo,
        )
        if (content is WatchContent.Photo) {
            val label = content.yearsAgo?.let { context.resources.getQuantityString(R.plurals.years_ago_short, it, it) }
                ?: context.getString(R.string.complication_short_name)
            val lines = listOfNotNull(content.title, content.place)
            return Parts(photo, label, lines.joinToString(" · "), text(lines.joinToString(", ")), symbol)
        }
        val label = context.getString(
            if (content == WatchContent.Locked) R.string.locked else R.string.complication_short_name,
        )
        val description = text(context.getString(R.string.complication_name))
        return Parts(null, label, message(context, content), description, symbol)
    }

    private fun smallPhoto(parts: Parts): SmallImage? =
        parts.photo?.let { SmallImage.Builder(it, SmallImageType.PHOTO).build() }

    private fun monochrome(parts: Parts): MonochromaticImage = MonochromaticImage.Builder(parts.symbol).build()

    private fun message(context: Context, content: WatchContent): String = context.getString(
        when (content) {
            WatchContent.Locked -> R.string.locked

            WatchContent.Empty -> R.string.empty_message

            is WatchContent.OpenPhone -> when (content.signedOut) {
                true -> R.string.signed_out_message
                false -> R.string.no_digest_message
            }

            is WatchContent.Photo -> R.string.complication_name
        },
    )

    private fun text(value: String): ComplicationText = PlainComplicationText.Builder(value).build()
}
