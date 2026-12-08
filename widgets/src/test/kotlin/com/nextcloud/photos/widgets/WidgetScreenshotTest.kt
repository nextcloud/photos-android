/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

/** The widgets as the launcher draws them (SPEC §7.22): Glance's RemoteViews applied to views, light and dark. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetScreenshotTest {
    private val small = DpSize(170.dp, 170.dp)
    private val wide = DpSize(340.dp, 170.dp)
    private val backup = DpSize(250.dp, 80.dp)

    /** A stand-in photo: a sunset-like gradient. */
    private fun photo(): Bitmap {
        val bitmap = Bitmap.createBitmap(PHOTO_WIDTH, PHOTO_HEIGHT, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply {
            shader = LinearGradient(
                0f,
                0f,
                0f,
                PHOTO_HEIGHT.toFloat(),
                Color.rgb(0x3E, 0x6D, 0x8E),
                Color.rgb(0xF2, 0xA6, 0x5A),
                Shader.TileMode.CLAMP,
            )
        }
        Canvas(bitmap).drawRect(0f, 0f, PHOTO_WIDTH.toFloat(), PHOTO_HEIGHT.toFloat(), paint)
        return bitmap
    }

    private fun capture(dark: Boolean, vararg widgets: Pair<DpSize, WidgetContent>) {
        if (dark) RuntimeEnvironment.setQualifiers("+night")
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.actionBar?.hide()
        val density = activity.resources.displayMetrics.density
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (dark) Color.rgb(0x20, 0x24, 0x28) else Color.rgb(0xE8, 0xEC, 0xF0))
            setPadding(PAD, PAD, PAD, PAD)
        }
        widgets.forEach { (size, content) ->
            val frame = FrameLayout(activity)
            val params = LinearLayout.LayoutParams(
                (size.width.value * density).roundToInt(),
                (size.height.value * density).roundToInt(),
            ).apply { bottomMargin = PAD }
            column.addView(frame, params)
            @OptIn(ExperimentalGlanceRemoteViewsApi::class)
            val remoteViews = runBlocking {
                GlanceRemoteViews().compose(activity, size) { GlanceTheme { WidgetLayout(content, null) } }.remoteViews
            }
            frame.addView(remoteViews.apply(activity, frame))
        }
        activity.setContentView(
            column,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        column.captureRoboImage()
    }

    private fun photos(dark: Boolean) = capture(
        dark,
        small to WidgetContent.Photo(photo(), "3 years ago", "Dec 7, 2023", "nc-photos://memory/years-3"),
        wide to WidgetContent.Photo(photo(), "Lisbon", "Jun 2, 2025", "nc-photos://photo/1"),
        small to WidgetContent.Message(WidgetContent.Reason.LOCKED, "On this day"),
        small to WidgetContent.Message(WidgetContent.Reason.EMPTY, "Favourites"),
        backup to WidgetContent.Backup("Up to date", active = false),
    )

    @Test
    fun widgets() = photos(dark = false)

    @Test
    fun widgetsDark() = photos(dark = true)

    private companion object {
        const val PHOTO_WIDTH = 400
        const val PHOTO_HEIGHT = 300
        const val PAD = 24
    }
}
