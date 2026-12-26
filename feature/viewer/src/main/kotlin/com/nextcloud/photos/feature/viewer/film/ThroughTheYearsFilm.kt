/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import android.content.res.Resources
import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.domain.films.FilmContent
import com.nextcloud.photos.core.domain.films.FilmPlan
import com.nextcloud.photos.core.domain.films.ThroughTheYears
import com.nextcloud.photos.core.domain.memories.MemorySlideshow
import com.nextcloud.photos.core.model.FilmChoice
import com.nextcloud.photos.core.model.FilmStyle
import com.nextcloud.photos.feature.viewer.R
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A person's "Through the years" film (SPEC §8, as iOS §16.6 FS-1) with its view model. */
@Composable
fun ThroughTheYearsRoute(
    person: String,
    pictures: FilmPictures,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ThroughTheYearsViewModel = hiltViewModel(key = "years-$person"),
    exportViewModel: FilmExportViewModel = hiltViewModel(key = "years-export-$person"),
) {
    LaunchedEffect(person) { viewModel.load(person, pictures) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val exportState by exportViewModel.state.collectAsStateWithLifecycle()
    val texts = yearsExportTexts(state)
    val title = stringResource(R.string.years_title)
    ThroughTheYearsFilm(
        state = state,
        pictures = pictures,
        onClose = onClose,
        onSpeed = viewModel::setSpeed,
        onBirthday = viewModel::setBirthday,
        modifier = modifier,
        musicPlayer = FilmMusicPlayer { file, playing, time, volume -> FilmMusicPlayback(file, playing, time, volume) },
        onExport = { exportViewModel.startYears(state, pictures, texts, title) },
        exporting = exportState != FilmExportState.Idle,
    )
    FilmExport(exportViewModel, exportState, yearsExportDetails())
}

/** "1080p · Calm · Calm music": the film is in the calm style, with its music (as iOS's export sheet says). */
@Composable
private fun yearsExportDetails(): String {
    val style = styleTitle(FilmStyle.CALM)
    return stringResource(R.string.film_export_details, style, stringResource(R.string.film_style_music, style))
}

/** The words the video draws in: the name, "THROUGH THE YEARS", the span and each face's date and age. */
@Composable
internal fun yearsExportTexts(state: YearsUiState): YearsExportTexts {
    val locale = LocalConfiguration.current.locales[0]
    val resources = LocalResources.current
    val label = stringResource(R.string.years_title).uppercase(locale)
    return remember(state.person, state.frames, state.period, state.birthday, locale, label) {
        val first = state.first
        val last = state.last
        YearsExportTexts(
            name = state.person,
            label = label,
            span = if (first != null && last != null) YearsTexts.span(first, last) else "",
            captions = state.frames.map { frame ->
                val date = frame.pick.sample.date
                YearsCaptionText(
                    YearsTexts.date(date, state.period, locale),
                    state.birthday?.let { YearsTexts.age(resources, date, it.date) },
                )
            },
        )
    }
}

/**
 * A person's face through the years (as iOS `ThroughTheYearsPlayer`): one photo per month (or season, or year), the
 * eyes level and in the same place in every frame, dissolving into each other, with the date and (with a birthday)
 * the age, to the calm style's music. The frames are square, so they fill a landscape or a portrait screen alike. A
 * tap shows or hides the controls: close, mute, Export video, the menu (speed, birthday), the scrubber and transport;
 * at the end "Play again" and Export video. Keys ← → Space M Escape. Without Recognize or without enough photos
 * across time it says why.
 */
@Composable
@Suppress("LongParameterList", "LongMethod", "CyclomaticComplexMethod") // the film's state lives here
fun ThroughTheYearsFilm(
    state: YearsUiState,
    pictures: FilmPictures,
    onClose: () -> Unit,
    onSpeed: (ThroughTheYears.Speed) -> Unit,
    onBirthday: (LocalDate?) -> Unit,
    modifier: Modifier = Modifier,
    musicPlayer: FilmMusicPlayer = FilmMusicPlayer.None,
    initialTime: Double = 0.0,
    initialPlaying: Boolean? = null,
    /** Where the frames are drawn; the main thread in tests, so they are ready when idle. */
    preparing: CoroutineDispatcher = Dispatchers.Default,
    /** Export video (as iOS); null where the film cannot be exported (previews). */
    onExport: (() -> Unit)? = null,
    /** The export is running or open: the film pauses. */
    exporting: Boolean = false,
) {
    val plan = remember(state.phase, state.frames.size, state.speed) { state.plan }
    val context = LocalContext.current
    val screenReader = remember(context) { touchExploration(context) }
    var time by rememberSaveable { mutableDoubleStateOf(initialTime) }
    var playing by rememberSaveable { mutableStateOf(initialPlaying ?: MemorySlideshow.startsPlaying(screenReader)) }
    var controls by remember { mutableStateOf(true) }
    var muted by rememberSaveable { mutableStateOf(false) }
    var editingBirthday by rememberSaveable { mutableStateOf(false) }
    val duration = plan?.duration ?: 0.0
    val ended = plan != null && time >= duration

    // A new speed: the film goes on from the same share of it.
    var lastDuration by remember { mutableDoubleStateOf(duration) }
    LaunchedEffect(duration) {
        if (lastDuration > 0 && duration > 0 && lastDuration != duration) time = time / lastDuration * duration
        lastDuration = duration
    }
    FilmClock(plan, playing, { time }, onTick = { time = minOf(duration, time + it) }, onEnd = { playing = false })
    KeepScreenOn()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { playing = false }
    LaunchedEffect(exporting) { if (exporting) playing = false }
    LaunchedEffect(controls, playing) {
        if (controls && playing && !screenReader) {
            kotlinx.coroutines.delay(MemorySlideshow.CONTROLS_HIDE_MS)
            controls = false
        }
    }
    val actions = FilmActions(
        onPlayPause = {
            if (ended) time = 0.0
            playing = !playing || ended
        },
        onPrevious = { plan?.let { time = it.previousStart(time) } },
        onNext = { plan?.let { p -> time = p.nextStart(time) ?: p.duration } },
        onMute = { muted = !muted },
        onClose = onClose,
        onSeek = { time = it.coerceIn(0.0, duration) },
        onReplay = {
            time = 0.0
            playing = true
        },
        onChoose = {},
        onExport = onExport,
    )
    FilmKeys(actions)
    val music = state.music
    if (plan != null && music != null) {
        musicPlayer.Content(music, playing && !muted && !ended, { time }) {
            (minOf(1.0, time / MUSIC_FADE_IN) * plan.brightness(time).coerceAtLeast(0.0)).toFloat()
        }
    }
    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                controls = !controls
            }
            .testTag(YEARS_TAG),
    ) {
        when (val phase = state.phase) {
            is YearsPhase.Loading -> Loading(state, phase)

            YearsPhase.NoRecognize -> Explanation(Icons.Outlined.Face, stringResource(R.string.years_no_recognize))

            YearsPhase.NotEnough ->
                Explanation(Icons.Outlined.CalendarMonth, stringResource(R.string.years_not_enough, state.person))

            YearsPhase.Failed -> Explanation(Icons.Outlined.Warning, stringResource(R.string.years_failed))

            YearsPhase.Ready -> if (plan != null) {
                YearsFrames(state, plan, { time }, pictures, preparing)
            }
        }
        if (plan != null && (controls || ended)) {
            FilmControls(
                title = state.person,
                time = time,
                duration = duration,
                playing = playing && !ended,
                ended = ended,
                hasSound = music != null,
                muted = muted,
                choice = FilmChoice.standard(hasOwnMusic = false),
                ownMusic = null,
                actions = actions,
                menu = { YearsMenu(state, onSpeed, onEditBirthday = { editingBirthday = true }) },
            )
        } else if (plan == null) {
            IconButton(
                onClick = onClose,
                colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White),
                modifier = Modifier.safeDrawingPadding().padding(4.dp),
            ) {
                Icon(Icons.Default.Close, stringResource(R.string.film_close))
            }
        }
    }
    if (editingBirthday) {
        BirthdayDialog(
            birthday = state.birthday?.date,
            canRemove = state.birthday?.fromContacts == false,
            onDismiss = { editingBirthday = false },
            onSave = {
                editingBirthday = false
                onBirthday(it)
            },
        )
    }
}

/** The faces on screen at the time, the title first; the film fades in from and out to black. */
@Composable
private fun YearsFrames(
    state: YearsUiState,
    plan: FilmPlan,
    time: () -> Double,
    pictures: FilmPictures,
    preparing: CoroutineDispatcher,
) {
    val rendered = rememberYearsFrames(state.frames, plan, time, pictures, preparing)
    val visible by remember(plan) { derivedStateOf { plan.layers(time()).map { it.segment } } }
    val description = yearsDescription(state, plan, time)
    BoxWithConstraints(Modifier.fillMaxSize().semantics { contentDescription = description }) {
        val text = YearsTextSize(minOf(maxWidth, maxHeight), maxHeight * CAPTION_BOTTOM)
        for (segment in visible) {
            val card = (plan.segments[segment].content as? FilmContent.Card)?.index
            if (card != null) key(segment) { YearsLayer(state, plan, segment, card, rendered, time, text) }
        }
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = (1 - plan.brightness(time())).toFloat().coerceIn(0f, 1f)
            }.background(Color.Black),
        )
    }
}

/** The size the words are made for (the frame's shorter side) and how far above the bottom the captions sit. */
private class YearsTextSize(val height: Dp, val bottom: Dp)

/** One card on screen: the title over the first face, or a face with its date and age; it fades with the clock. */
@Composable
@Suppress("LongParameterList")
private fun YearsLayer(
    state: YearsUiState,
    plan: FilmPlan,
    segment: Int,
    card: Int,
    rendered: Map<Int, Bitmap>,
    time: () -> Double,
    text: YearsTextSize,
) {
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            alpha = (plan.layers(time()).firstOrNull { it.segment == segment }?.opacity ?: 0.0).toFloat()
        },
    ) {
        val face = rendered[if (card == 0) 0 else card - 1]
        if (face != null) {
            Image(
                face.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (card == 0) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = TITLE_DIM)))
            YearsTitle(state, text.height)
        } else {
            YearsCaption(state, card - 1, text)
        }
    }
}

/**
 * The aligned faces around the time, drawn ahead (the next few seconds) and let go once behind: a film of a hundred
 * faces never holds them all.
 */
@Composable
private fun rememberYearsFrames(
    frames: List<YearsFrame>,
    plan: FilmPlan,
    time: () -> Double,
    pictures: FilmPictures,
    preparing: CoroutineDispatcher,
): Map<Int, Bitmap> {
    val rendered = remember(frames) { mutableStateMapOf<Int, Bitmap>() }
    LaunchedEffect(frames, plan) {
        snapshotFlow { wantedFrames(plan, time()) }.distinctUntilChanged().collect { wanted ->
            rendered.keys.filter { it !in wanted }.forEach { rendered.remove(it) }
            for (index in wanted.sorted().filter { it !in rendered }) {
                val frame = frames.getOrNull(index) ?: continue
                render(frame, pictures, preparing)?.let { rendered[index] = it }
            }
        }
    }
    return rendered
}

/** A face drawn aligned, square; null when its picture cannot be loaded. */
private suspend fun render(frame: YearsFrame, pictures: FilmPictures, preparing: CoroutineDispatcher): Bitmap? {
    val source = pictures.load(frame.item, ThroughTheYearsViewModel.SOURCE_PIXELS) ?: return null
    return withContext(preparing) { YearsFaces.frame(source, frame.eyes, frame.eyesWidth, SIDE) }
}

/** The faces on screen within the next few seconds (and the first, for the title). */
private fun wantedFrames(plan: FilmPlan, time: Double): Set<Int> = plan.segments
    .filter { it.end + BEHIND >= time && it.start <= time + AHEAD }
    .mapNotNull { segment -> (segment.content as? FilmContent.Card)?.index?.takeIf { it > 0 }?.minus(1) }
    .toSet() + 0

/** What TalkBack says: the name, then the date and age of the face on screen. */
@Composable
private fun yearsDescription(state: YearsUiState, plan: FilmPlan, time: () -> Double): String {
    val title = stringResource(R.string.years_title)
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    val card by remember(plan) {
        derivedStateOf {
            plan.segmentIndex(time())?.let { (plan.segments[it].content as? FilmContent.Card)?.index } ?: 0
        }
    }
    if (card == 0) return listOf(state.person, title).joinToString(", ")
    val frame = state.frames.getOrNull(card - 1) ?: return state.person
    val date = YearsTexts.date(frame.pick.sample.date, state.period, locale)
    val age = state.birthday?.let { YearsTexts.age(resources, frame.pick.sample.date, it.date) }
    return listOfNotNull(state.person, date, age).joinToString(", ")
}

/** The title card: the person's name, "Through the years" and the span of years (as iOS `YearsTitle`). */
@Composable
private fun YearsTitle(state: YearsUiState, height: Dp) {
    val first = state.first ?: return
    val last = state.last ?: return
    val shadow = Shadow(Color.Black.copy(alpha = SHADOW), blurRadius = TEXT_SHADOW)
    Column(
        Modifier.fillMaxSize().padding(horizontal = height * TITLE_SIDES),
        verticalArrangement = Arrangement.spacedBy(height * TITLE_SPACING, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            state.person,
            style = TextStyle(
                fontSize = (height.value * NAME_SIZE).sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Serif,
                shadow = shadow,
            ),
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        Text(
            stringResource(R.string.years_title).uppercase(LocalConfiguration.current.locales[0]),
            style = TextStyle(
                fontSize = (height.value * LABEL_SIZE).sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (height.value * LABEL_TRACKING).sp,
                shadow = shadow,
            ),
            color = Color.White,
        )
        Text(
            YearsTexts.span(first, last),
            style = TextStyle(
                fontSize = (height.value * SPAN_SIZE).sp,
                fontFamily = FontFamily.Serif,
                fontStyle = FontStyle.Italic,
                shadow = shadow,
            ),
            color = Color.White,
        )
    }
}

/** The date and age under a face (as iOS `YearsCaption`). */
@Composable
private fun YearsCaption(state: YearsUiState, index: Int, text: YearsTextSize) {
    val height = text.height
    val frame = state.frames.getOrNull(index) ?: return
    val locale = LocalConfiguration.current.locales[0]
    val resources = LocalResources.current
    val date = frame.pick.sample.date
    val age = state.birthday?.let { YearsTexts.age(resources, date, it.date) }
    val shadow = Shadow(Color.Black.copy(alpha = CAPTION_SHADOW), blurRadius = TEXT_SHADOW)
    Column(
        Modifier.fillMaxSize().padding(bottom = text.bottom),
        verticalArrangement = Arrangement.spacedBy(height * CAPTION_SPACING, Alignment.Bottom),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            YearsTexts.date(date, state.period, locale),
            style = TextStyle(
                fontSize = (height.value * DATE_SIZE).sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Serif,
                shadow = shadow,
            ),
            color = Color.White,
        )
        if (age != null) {
            Text(
                age,
                style = TextStyle(
                    fontSize = (height.value * AGE_SIZE).sp,
                    fontWeight = FontWeight.Medium,
                    shadow = shadow,
                ),
                color = Color.White.copy(alpha = AGE_ALPHA),
            )
        }
    }
}

/** While the faces are lined up: the latest one, what happens and how far it is. */
@Composable
private fun Loading(state: YearsUiState, phase: YearsPhase.Loading) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val latest = state.latest
        if (latest != null) {
            Image(
                latest.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .size(LATEST_SIZE)
                    .clip(CircleShape)
                    .border(1.dp, Color.White.copy(alpha = RING), CircleShape),
            )
        } else {
            Icon(Icons.Outlined.Face, null, Modifier.size(LATEST_ICON), tint = Color.White.copy(alpha = RING_ICON))
        }
        Text(
            stringResource(R.string.years_loading, state.person),
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        if (phase.total > 0) {
            LinearProgressIndicator(
                progress = { phase.done.toFloat() / phase.total },
                modifier = Modifier.widthIn(max = PROGRESS_WIDTH).fillMaxWidth(),
                color = Color.White,
                trackColor = Color.White.copy(alpha = RING),
            )
        }
    }
}

@Composable
private fun Explanation(icon: ImageVector, text: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(LATEST_ICON), tint = Color.White.copy(alpha = RING_ICON))
        Text(
            stringResource(R.string.years_title),
            color = Color.White,
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text,
            color = Color.White.copy(alpha = AGE_ALPHA),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
    }
}

/** The film's menu: speed (Slow, Normal, Fast) and the birthday (as iOS's Options menu). */
@Composable
private fun YearsMenu(state: YearsUiState, onSpeed: (ThroughTheYears.Speed) -> Unit, onEditBirthday: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { open = true },
            colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White),
        ) {
            Icon(Icons.Default.MoreVert, stringResource(R.string.years_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(
                stringResource(R.string.years_speed),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            for (speed in ThroughTheYears.Speed.entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(speedTitle(speed))) },
                    onClick = {
                        open = false
                        onSpeed(speed)
                    },
                    leadingIcon = {
                        if (speed == state.speed) {
                            Icon(Icons.Default.Check, null)
                        } else {
                            Box(Modifier.size(24.dp))
                        }
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (state.birthday == null) R.string.years_add_birthday else R.string.years_change_birthday,
                        ),
                    )
                },
                onClick = {
                    open = false
                    onEditBirthday()
                },
            )
        }
    }
}

private fun speedTitle(speed: ThroughTheYears.Speed) = when (speed) {
    ThroughTheYears.Speed.SLOW -> R.string.years_speed_slow
    ThroughTheYears.Speed.NORMAL -> R.string.years_speed_normal
    ThroughTheYears.Speed.FAST -> R.string.years_speed_fast
}

/** The birthday, kept on this device; one from Contacts can be changed here but not removed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BirthdayDialog(
    birthday: LocalDate?,
    canRemove: Boolean,
    onDismiss: () -> Unit,
    onSave: (LocalDate?) -> Unit,
) {
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = birthday?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    picker.selectedDateMillis?.let {
                        onSave(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                    } ?: onDismiss()
                },
            ) { Text(stringResource(R.string.years_birthday_save)) }
        },
        dismissButton = {
            if (canRemove) {
                TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.years_birthday_remove)) }
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.film_export_cancel)) }
        },
    ) {
        DatePicker(picker, title = { Text(stringResource(R.string.years_birthday), Modifier.padding(16.dp)) })
    }
}

/** The words of the film (as iOS `YearsText`). */
object YearsTexts {
    /** The date under a face: the month and year, or the year for films that take one photo a year. */
    fun date(date: LocalDate, period: ThroughTheYears.Period, locale: Locale): String {
        val skeleton = if (period == ThroughTheYears.Period.YEAR) "yyyy" else "MMMMyyyy"
        return date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale))
    }

    /** "5 years old", "8 months old"; null before the birthday. */
    fun age(resources: Resources, date: LocalDate, birthday: LocalDate): String? {
        val age = ThroughTheYears.age(date, birthday) ?: return null
        val years = age.years
        return if (years != null) {
            resources.getQuantityString(R.plurals.years_age_years, years, years)
        } else {
            val months = age.months ?: 0
            resources.getQuantityString(R.plurals.years_age_months, months, months)
        }
    }

    /** "2015 – 2024", or one year. */
    fun span(first: LocalDate, last: LocalDate): String =
        if (first.year == last.year) "${first.year}" else "${first.year} – ${last.year}"
}

const val YEARS_TAG = "through-the-years"

/** Frames are drawn square, this large (as iOS: they fill a landscape or a portrait screen alike). */
private const val SIDE = 1280
private const val AHEAD = 5.0
private const val BEHIND = 1.0
private const val MUSIC_FADE_IN = 1.5
private const val TITLE_DIM = 0.55f
private const val SHADOW = 0.6f
private const val CAPTION_SHADOW = 0.7f
private const val TEXT_SHADOW = 12f
private const val NAME_SIZE = 0.085f
private const val LABEL_SIZE = 0.026f
private const val LABEL_TRACKING = 0.004f
private const val SPAN_SIZE = 0.032f
private const val DATE_SIZE = 0.05f
private const val AGE_SIZE = 0.03f
private const val AGE_ALPHA = 0.85f
private const val TITLE_SIDES = 0.08f
private const val TITLE_SPACING = 0.014f

/** Above the controls at the bottom of a tall screen (iOS: 8 % of the frame). */
private const val CAPTION_BOTTOM = 0.17f
private const val CAPTION_SPACING = 0.006f
private const val RING = 0.3f
private const val RING_ICON = 0.5f
private val LATEST_SIZE = 180.dp
private val LATEST_ICON = 80.dp
private val PROGRESS_WIDTH = 260.dp
