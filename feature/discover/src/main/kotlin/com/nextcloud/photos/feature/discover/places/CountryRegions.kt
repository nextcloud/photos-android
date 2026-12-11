/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import androidx.annotation.StringRes
import com.nextcloud.photos.core.model.Places
import com.nextcloud.photos.feature.discover.R
import java.util.Locale

/**
 * The world's countries by continent (TG-3, as iOS `CountryRegions` from `Locale.Region.continent`): CLDR's UN M.49
 * continents — Africa, Americas, Asia, Europe, Oceania — with their ISO 3166 territories (CLDR 46's containment, as
 * ICU gives it; Android does not expose ICU's `Region`). A code not in the table is under "Other".
 */
object CountryRegions {
    /** A continent: its UN M.49 [code] ("150"), its name and its countries' codes. */
    enum class Continent(val code: String, @param:StringRes val title: Int, countries: String) {
        AFRICA(
            "002",
            R.string.travel_continent_africa,
            "AO BF BI BJ BW CD CF CG CI CM CV DJ DZ EG EH ER ET GA GH GM GN GQ GW KE KM LR LS LY MA MG ML MR MU MW " +
                "MZ NA NE NG RE RW SC SD SH SL SN SO SS ST SZ TD TF TG TN TZ UG YT ZA ZM ZW",
        ),
        AMERICAS(
            "019",
            R.string.travel_continent_americas,
            "AG AI AR AW BB BL BM BO BQ BR BS BV BZ CA CL CO CR CU CW DM DO EC FK GD GF GL GP GS GT GY HN HT JM KN " +
                "KY LC MF MQ MS MX NI PA PE PM PR PY SR SV SX TC TT US UY VC VE VG VI",
        ),
        ASIA(
            "142",
            R.string.travel_continent_asia,
            "AE AF AM AZ BD BH BN BT CN CY GE HK ID IL IN IQ IR JO JP KG KH KP KR KW KZ LA LB LK MM MN MO MV MY NP " +
                "OM PH PK PS QA SA SG SY TH TJ TL TM TR TW UZ VN YE",
        ),
        EUROPE(
            "150",
            R.string.travel_continent_europe,
            "AD AL AT AX BA BE BG BY CH CZ DE DK EE ES FI FO FR GB GG GI GR HR HU IE IM IS IT JE LI LT LU LV MC MD " +
                "ME MK MT NL NO PL PT RO RS RU SE SI SJ SK SM UA VA XK",
        ),
        OCEANIA(
            "009",
            R.string.travel_continent_oceania,
            "AQ AS AU CC CK CX FJ FM GU HM KI MH MP NC NF NR NU NZ PF PG PN PW SB TK TO TV UM VU WF WS",
        ),
        ;

        val countries: List<String> = countries.split(' ')
    }

    private val byCountry: Map<String, Continent> =
        Continent.entries.flatMap { continent -> continent.countries.map { it to continent } }.toMap()

    /** The continent of [country] (ISO 3166 alpha-2), or null for one not in the table. */
    fun continentOf(country: String): Continent? = byCountry[country.uppercase(Locale.ROOT)]

    /** A continent's countries sorted by their names in [locale]. */
    fun countries(continent: Continent, locale: Locale = Locale.getDefault()): List<String> =
        continent.countries.sortedBy { Places.countryName(it, locale) }
}
