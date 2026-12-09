/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.organize

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PinDrop
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale

/** The place tab (SPEC §7.16, as iOS `LocationFixForm`). */
internal fun LazyListScope.placeForm(state: MetadataEditUiState, onPlace: (PlaceForm) -> Unit, map: LocationPickerMap) {
    val form = state.place
    item(key = "remove") {
        ListItem(
            headlineContent = { Text(stringResource(R.string.organize_remove_location)) },
            trailingContent = { Switch(checked = form.remove, onCheckedChange = { onPlace(form.copy(remove = it)) }) },
        )
    }
    if (!form.remove) {
        heading("place", R.string.organize_tab_place)
        item(key = "map") { PlaceMap(state, onPlace, map) }
        footer("map-hint", R.string.organize_map_hint)
        item(key = "coordinates") { CoordinatesField(form, onPlace) }
        val located = state.located.size
        if (located > 0 && located < state.photos.size) {
            item(key = "only-missing") {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.organize_only_missing)) },
                    trailingContent = {
                        Switch(checked = form.onlyMissing, onCheckedChange = { onPlace(form.copy(onlyMissing = it)) })
                    },
                )
            }
        }
    }
    item(key = "summary") { PlaceSummary(state) }
}

@Composable
private fun PlaceMap(state: MetadataEditUiState, onPlace: (PlaceForm) -> Unit, map: LocationPickerMap) {
    val form = state.place
    var center by remember { mutableStateOf<LatLng?>(null) }
    val dots = remember(state.photos) {
        state.located.mapNotNull { photo ->
            val latitude = photo.item.latitude
            val longitude = photo.item.longitude
            if (latitude != null && longitude != null) LatLng(latitude, longitude) else null
        }
    }
    val chosen = form.latitude?.let { latitude -> form.longitude?.let { LatLng(latitude, it) } }
    Column(Modifier.padding(horizontal = 16.dp)) {
        map.Map(
            modifier = Modifier.fillMaxWidth().height(MAP_HEIGHT).clip(MaterialTheme.shapes.medium),
            start = chosen ?: dots.firstOrNull(),
            dots = dots,
            chosen = chosen,
            onCenter = { center = it },
        )
        FilledTonalButton(
            onClick = { center?.let { onPlace(form.copy(latitude = it.latitude, longitude = it.longitude)) } },
            enabled = center != null,
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Icon(Icons.Outlined.PinDrop, contentDescription = null)
            Text(stringResource(R.string.organize_use_place), Modifier.padding(start = 8.dp))
        }
    }
}

/** The chosen position as text, which can also be typed or pasted ("38.7174, -9.1331"). */
@Composable
private fun CoordinatesField(form: PlaceForm, onPlace: (PlaceForm) -> Unit) {
    val shown = Coordinates.format(form.latitude, form.longitude)
    var text by rememberSaveable { mutableStateOf(shown) }
    // A place picked on the map replaces the text; what is being typed stays as typed.
    LaunchedEffect(shown) {
        val typed = Coordinates.parse(text)?.let { Coordinates.format(it.latitude, it.longitude) }.orEmpty()
        if (typed != shown) text = shown
    }
    OutlinedTextField(
        value = text,
        onValueChange = { value ->
            text = value
            Coordinates.parse(value)?.let { onPlace(form.copy(latitude = it.latitude, longitude = it.longitude)) }
        },
        label = { Text(stringResource(R.string.organize_coordinates)) },
        isError = text.isNotBlank() && Coordinates.parse(text) == null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** "Sets the place of 5 items. 2 of them had another one." and the like. */
@Composable
private fun PlaceSummary(state: MetadataEditUiState) {
    val form = state.place
    val targets = state.placeTargets
    val text = when {
        form.remove -> pluralStringResource(R.plurals.organize_summary_remove, targets.size, targets.size)

        form.latitude == null || form.longitude == null ->
            pluralStringResource(R.plurals.organize_summary_choose, targets.size, targets.size)

        else -> {
            val replaced = targets.count { it.hasLocation }
            val set = pluralStringResource(R.plurals.organize_summary_set, targets.size, targets.size)
            if (replaced >
                0
            ) {
                set + " " + pluralStringResource(R.plurals.organize_summary_replaced, replaced, replaced)
            } else {
                set
            }
        }
    }
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
}

/** Decimal degrees as text and back. */
object Coordinates {
    private val separator = Regex("""[\s,;]+""")
    private const val MAX_LATITUDE = 90.0
    private const val MAX_LONGITUDE = 180.0

    fun format(latitude: Double?, longitude: Double?): String =
        if (latitude == null || longitude == null) "" else String.format(Locale.ROOT, "%.5f, %.5f", latitude, longitude)

    /** "38.7174, -9.1331" (comma, semicolon or space between); null when it is not a position. */
    fun parse(text: String): LatLng? {
        val numbers = text.trim().split(separator).filter { it.isNotEmpty() }.map { it.toDoubleOrNull() ?: Double.NaN }
        val latitude = numbers.firstOrNull()?.takeIf { numbers.size == 2 && it in -MAX_LATITUDE..MAX_LATITUDE }
        val longitude = numbers.lastOrNull()?.takeIf { it in -MAX_LONGITUDE..MAX_LONGITUDE }
        return if (latitude != null && longitude != null) LatLng(latitude, longitude) else null
    }
}

private val MAP_HEIGHT = 280.dp
