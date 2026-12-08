/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider

/**
 * A widget's look (SPEC §7.22): the photo fills it, with its title and day on a soft shade at the bottom; without a
 * photo, a symbol and a line in the theme's colours. [onClick] is what a tap does.
 */
@Composable
fun WidgetLayout(content: WidgetContent, onClick: Action?) {
    val base = GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(CORNER)
        .background(GlanceTheme.colors.widgetBackground)
    Box(
        modifier = if (onClick != null) base.clickable(onClick) else base,
        contentAlignment = Alignment.BottomStart,
    ) {
        when (content) {
            is WidgetContent.Photo -> PhotoLayout(content)
            is WidgetContent.Message -> MessageLayout(content)
            is WidgetContent.Backup -> BackupLayout(content)
        }
    }
}

@Composable
private fun PhotoLayout(content: WidgetContent.Photo) {
    val small = LocalSize.current.height < SMALL_HEIGHT
    if (content.image != null) {
        Image(
            provider = ImageProvider(content.image),
            contentDescription = listOfNotNull(content.title, content.subtitle).joinToString(", "),
            contentScale = ContentScale.Crop,
            modifier = GlanceModifier.fillMaxSize(),
        )
        // A soft shade at the bottom keeps the title readable on bright photos.
        Image(
            provider = ImageProvider(R.drawable.widget_scrim),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = GlanceModifier.fillMaxSize(),
        )
    } else {
        Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Symbol(R.drawable.ic_widget_photo)
        }
    }
    val color = if (content.image != null) ColorProvider(Color.White) else GlanceTheme.colors.onSurface
    Column(GlanceModifier.fillMaxWidth().padding(if (small) PADDING_SMALL else PADDING)) {
        Text(
            text = content.title,
            maxLines = 1,
            style = TextStyle(color = color, fontSize = TITLE_SIZE, fontWeight = FontWeight.Medium),
        )
        if (content.subtitle != null && !small) {
            Text(text = content.subtitle, maxLines = 1, style = TextStyle(color = color, fontSize = DETAIL_SIZE))
        }
    }
}

@Composable
private fun MessageLayout(content: WidgetContent.Message) {
    val context = LocalContext.current
    val (icon, line) = when (content.reason) {
        WidgetContent.Reason.LOCKED -> R.drawable.ic_widget_lock to context.getString(R.string.widget_locked)
        WidgetContent.Reason.SIGNED_OUT -> R.drawable.ic_widget_account to context.getString(R.string.widget_log_in)
        WidgetContent.Reason.EMPTY -> R.drawable.ic_widget_photo to context.getString(R.string.widget_no_photos)
    }
    Column(
        modifier = GlanceModifier.fillMaxSize().padding(PADDING),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Symbol(icon)
        Spacer(GlanceModifier.height(GAP))
        Text(
            text = content.title,
            maxLines = 1,
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = TITLE_SIZE,
                fontWeight = FontWeight.Medium,
            ),
        )
        Text(
            text = line,
            maxLines = 2,
            style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = DETAIL_SIZE),
        )
    }
}

@Composable
private fun BackupLayout(content: WidgetContent.Backup) {
    val context = LocalContext.current
    Row(
        modifier = GlanceModifier.fillMaxSize().padding(PADDING)
            .semantics { contentDescription = context.getString(R.string.widget_backup) + ", " + content.status },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_widget_backup),
            contentDescription = null,
            colorFilter = ColorFilter.tint(
                if (content.active) GlanceTheme.colors.primary else GlanceTheme.colors.onSurfaceVariant,
            ),
            modifier = GlanceModifier.size(SYMBOL),
        )
        Spacer(GlanceModifier.width(GAP))
        Column {
            Text(
                text = context.getString(R.string.widget_backup),
                maxLines = 1,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = TITLE_SIZE,
                    fontWeight = FontWeight.Medium,
                ),
            )
            Text(
                text = content.status,
                maxLines = 2,
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = DETAIL_SIZE),
            )
        }
    }
}

@Composable
private fun Symbol(icon: Int) {
    Image(
        provider = ImageProvider(icon),
        contentDescription = null,
        colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant),
        modifier = GlanceModifier.size(SYMBOL),
    )
}

private val CORNER = 16.dp
private val PADDING = 12.dp
private val PADDING_SMALL = 8.dp
private val GAP = 8.dp
private val SYMBOL = 28.dp
private val SMALL_HEIGHT = 100.dp
private val TITLE_SIZE = 14.sp
private val DETAIL_SIZE = 12.sp
