/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.extras

import android.content.res.Resources
import com.nextcloud.photos.core.data.R
import com.nextcloud.photos.core.domain.extras.WeeklyPrompt

/** The weekly prompts' themes in the user's language: a title and a hint where to look (as iOS `PromptTheme`). */
object PromptThemes {
    private val TEXTS: Map<String, Pair<Int, Int>> = mapOf(
        "reflections" to (R.string.prompt_reflections to R.string.prompt_reflections_hint),
        "something-blue" to (R.string.prompt_something_blue to R.string.prompt_something_blue_hint),
        "hands" to (R.string.prompt_hands to R.string.prompt_hands_hint),
        "morning-light" to (R.string.prompt_morning_light to R.string.prompt_morning_light_hint),
        "doors" to (R.string.prompt_doors to R.string.prompt_doors_hint),
        "something-you-made" to (R.string.prompt_something_you_made to R.string.prompt_something_you_made_hint),
        "shadows" to (R.string.prompt_shadows to R.string.prompt_shadows_hint),
        "red" to (R.string.prompt_red to R.string.prompt_red_hint),
        "close-up" to (R.string.prompt_close_up to R.string.prompt_close_up_hint),
        "through-a-window" to (R.string.prompt_through_a_window to R.string.prompt_through_a_window_hint),
        "patterns" to (R.string.prompt_patterns to R.string.prompt_patterns_hint),
        "a-small-joy" to (R.string.prompt_a_small_joy to R.string.prompt_a_small_joy_hint),
        "green" to (R.string.prompt_green to R.string.prompt_green_hint),
        "symmetry" to (R.string.prompt_symmetry to R.string.prompt_symmetry_hint),
        "home" to (R.string.prompt_home to R.string.prompt_home_hint),
        "motion" to (R.string.prompt_motion to R.string.prompt_motion_hint),
        "textures" to (R.string.prompt_textures to R.string.prompt_textures_hint),
        "yellow" to (R.string.prompt_yellow to R.string.prompt_yellow_hint),
        "look-up" to (R.string.prompt_look_up to R.string.prompt_look_up_hint),
        "something-old" to (R.string.prompt_something_old to R.string.prompt_something_old_hint),
        "silhouettes" to (R.string.prompt_silhouettes to R.string.prompt_silhouettes_hint),
        "street-life" to (R.string.prompt_street_life to R.string.prompt_street_life_hint),
        "circles" to (R.string.prompt_circles to R.string.prompt_circles_hint),
        "water" to (R.string.prompt_water to R.string.prompt_water_hint),
        "the-view-from-here" to (R.string.prompt_the_view_from_here to R.string.prompt_the_view_from_here_hint),
        "orange" to (R.string.prompt_orange to R.string.prompt_orange_hint),
        "stairs" to (R.string.prompt_stairs to R.string.prompt_stairs_hint),
        "breakfast" to (R.string.prompt_breakfast to R.string.prompt_breakfast_hint),
        "leading-lines" to (R.string.prompt_leading_lines to R.string.prompt_leading_lines_hint),
        "tiny-things" to (R.string.prompt_tiny_things to R.string.prompt_tiny_things_hint),
        "black-and-white" to (R.string.prompt_black_and_white to R.string.prompt_black_and_white_hint),
        "signs" to (R.string.prompt_signs to R.string.prompt_signs_hint),
        "sky" to (R.string.prompt_sky to R.string.prompt_sky_hint),
        "from-above" to (R.string.prompt_from_above to R.string.prompt_from_above_hint),
        "flowers" to (R.string.prompt_flowers to R.string.prompt_flowers_hint),
        "night" to (R.string.prompt_night to R.string.prompt_night_hint),
        "something-new" to (R.string.prompt_something_new to R.string.prompt_something_new_hint),
        "frame-in-a-frame" to (R.string.prompt_frame_in_a_frame to R.string.prompt_frame_in_a_frame_hint),
        "animals" to (R.string.prompt_animals to R.string.prompt_animals_hint),
        "pink" to (R.string.prompt_pink to R.string.prompt_pink_hint),
        "wheels" to (R.string.prompt_wheels to R.string.prompt_wheels_hint),
        "contrast" to (R.string.prompt_contrast to R.string.prompt_contrast_hint),
        "self-portrait" to (R.string.prompt_self_portrait to R.string.prompt_self_portrait_hint),
        "books" to (R.string.prompt_books to R.string.prompt_books_hint),
        "golden-hour" to (R.string.prompt_golden_hour to R.string.prompt_golden_hour_hint),
        "curves" to (R.string.prompt_curves to R.string.prompt_curves_hint),
        "weather" to (R.string.prompt_weather to R.string.prompt_weather_hint),
        "numbers" to (R.string.prompt_numbers to R.string.prompt_numbers_hint),
        "white" to (R.string.prompt_white to R.string.prompt_white_hint),
        "music" to (R.string.prompt_music to R.string.prompt_music_hint),
        "minimal" to (R.string.prompt_minimal to R.string.prompt_minimal_hint),
        "together" to (R.string.prompt_together to R.string.prompt_together_hint),
    )

    fun title(resources: Resources, theme: String): String =
        TEXTS[theme]?.let { resources.getString(it.first) } ?: theme

    fun hint(resources: Resources, theme: String): String = TEXTS[theme]?.let {
        resources.getString(it.second)
    }.orEmpty()

    /** The album the week's photos go into: "Prompt: Reflections"; the theme comes back after a year and adds to it. */
    fun albumName(resources: Resources, prompt: WeeklyPrompt): String =
        resources.getString(R.string.prompt_album, title(resources, prompt.theme))
}
