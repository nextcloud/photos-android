/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.demo

import com.nextcloud.photos.core.database.library.MediaEntity
import com.nextcloud.photos.core.model.PhotosConfig
import java.time.Instant
import java.time.ZoneOffset
import kotlin.random.Random

/**
 * The synthetic library of the benchmarks (SPEC §13): [count] photos over ten years, newest first, the same for every
 * run (fixed seed and end date). Gaps between photos are random, so days have from none to dozens of photos, as in a
 * real library; a few are favourites. All are photos: videos and motion photos would read their headers from a server.
 */
internal object DemoItems {
    /** The newest photo; fixed so that day headers and sections are the same on every run. */
    private val END: Instant = Instant.parse("2026-11-30T18:00:00Z")
    private const val SPAN_SECONDS = 10 * 365 * 24 * 60 * 60L
    private const val SEED = 13
    private const val FAVORITE_EVERY = 31
    private const val PORTRAIT_EVERY = 3
    private const val LONG_SIDE = 4032
    private const val SHORT_SIDE = 3024
    private const val SIZE_BYTES = 3_000_000L

    /** Real BlurHashes (from blurha.sh), so that tiles decode one while their preview loads, as with a real server. */
    private val BLUR_HASHES = listOf(
        "LEHV6nWB2yk8pyo0adR*.7kCMdnj",
        "LGF5]+Yk^6#M@-5c,1J5@[or[Q6.",
        "L6PZfSi_.AyE_3t7t7R**0o#DgR4",
        "LKO2?U%2Tw=w]~RBVZRi};RPxuwH",
    )

    fun generate(count: Int): Sequence<MediaEntity> = sequence {
        val random = Random(SEED)
        val meanGap = SPAN_SECONDS / count.coerceAtLeast(1)
        var time = END.epochSecond
        val root = PhotosConfig().sourceFolders.first()
        for (index in 0 until count) {
            // Exponential gaps: bursts of photos and quiet weeks.
            time -= (-meanGap * kotlin.math.ln(1 - random.nextDouble())).toLong().coerceAtLeast(1)
            val fileId = (index + 1).toLong()
            val year = Instant.ofEpochSecond(time).atOffset(ZoneOffset.UTC).year
            val name = "IMG_%06d.jpg".format(index + 1)
            val portrait = index % PORTRAIT_EVERY == 0
            yield(
                MediaEntity(
                    fileId = fileId,
                    path = "$root/$year/$name",
                    name = name,
                    mimeType = "image/jpeg",
                    kind = "IMAGE",
                    size = SIZE_BYTES,
                    etag = "demo-$fileId",
                    modifiedTime = time,
                    uploadTime = time,
                    captureTime = time,
                    width = if (portrait) SHORT_SIDE else LONG_SIDE,
                    height = if (portrait) LONG_SIDE else SHORT_SIDE,
                    latitude = null,
                    longitude = null,
                    place = null,
                    placeCountry = null,
                    favorite = index % FAVORITE_EVERY == 0,
                    permissions = "RGDNVW",
                    mountType = null,
                    ownerId = "demo",
                    hasPreview = true,
                    blurHash = BLUR_HASHES[index % BLUR_HASHES.size],
                    livePhotoPeer = null,
                    isLivePhotoVideo = false,
                    caption = null,
                    sourceRoot = root,
                    syncGeneration = 0,
                ),
            )
        }
    }
}
