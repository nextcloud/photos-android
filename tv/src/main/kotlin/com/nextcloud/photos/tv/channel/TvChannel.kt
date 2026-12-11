/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.channel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.graphics.drawable.toBitmap
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.nextcloud.android.common.ui.image.model.NextcloudPreviewRequest
import com.nextcloud.android.common.ui.image.model.PreviewSize
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.ui.memories.MemoryText
import com.nextcloud.photos.tv.R
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** What the channel shows: the newest memories in the Home shelf's order, at most [LIMIT] (as iOS's Top Shelf). */
object TvChannelPlan {
    const val LIMIT = 8

    fun memories(all: List<Memory>): List<Memory> = all.take(LIMIT)

    /** A cover's file name: unique per memory and cover version, safe as a path segment. */
    fun coverName(memory: Memory): String =
        "${memory.id.filter { it.isLetterOrDigit() }.take(MAX_ID)}-${memory.cover}-" +
            "${memory.coverEtag.filter { it.isLetterOrDigit() }.take(MAX_ID)}.jpg"

    fun isValidCoverName(name: String): Boolean =
        name.endsWith(".jpg") && name.all { it.isLetterOrDigit() || it == '-' || it == '.' } && !name.contains("..")

    private const val MAX_ID = 32
}

/**
 * The TV app's channel on the home screen (SPEC §9: the Top Shelf counterpart): the newest memories as 16:9 cards with
 * their covers; a card opens the memory. Made anew when the memories change; removed when the account is logged out.
 * The covers are kept in the app's folder and served to the launcher by [TvChannelArtProvider], so the launcher
 * needs no account.
 */
@Singleton
class TvChannel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val memories: MemoriesRepository,
    private val imageLoader: dagger.Lazy<ImageLoader>,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val folder = File(context.filesDir, FOLDER)

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    fun start(scope: CoroutineScope) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        scope.launch {
            accounts.currentAccount.distinctUntilChanged { a, b -> a?.id == b?.id }
                .flatMapLatest { account ->
                    if (account == null) {
                        flowOf(null)
                    } else {
                        memories.memories(account.id).map { account to TvChannelPlan.memories(it.all) }
                    }
                }
                .distinctUntilChanged()
                .debounce(DEBOUNCE_MILLIS)
                .collect { content ->
                    runCatching { if (content == null) clear() else publish(content.first, content.second) }
                        .onFailure { PhotosLog.w(TAG, "Channel not updated", it) }
                }
        }
    }

    @SuppressLint("RestrictedApi")
    private suspend fun publish(account: Account, list: List<Memory>) = withContext(Dispatchers.IO) {
        val helper = PreviewChannelHelper(context)
        val channelId = channelId(helper)
        prefs.getStringSet(PROGRAMS, emptySet()).orEmpty().forEach { helper.deletePreviewProgram(it.toLong()) }
        folder.mkdirs()
        val locale = context.resources.configuration.locales[0]
        val programs = list.mapNotNull { memory ->
            val cover = cover(account, memory) ?: return@mapNotNull null
            val program = PreviewProgram.Builder()
                .setChannelId(channelId)
                .setType(TvContractCompat.PreviewPrograms.TYPE_CLIP)
                .setTitle(MemoryText.title(context.resources, memory, locale))
                .setDescription(MemoryText.dateLine(context.resources, memory, locale))
                .setPosterArtUri(cover)
                .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
                .setIntentUri(Uri.parse(TvLink.Memory(memory.id, play = false).uri))
                .setInternalProviderId(memory.id)
                .build()
            helper.publishPreviewProgram(program)
        }
        prefs.edit { putStringSet(PROGRAMS, programs.map { it.toString() }.toSet()) }
        val names = list.map(TvChannelPlan::coverName).toSet()
        // The Watch Next row's pictures share the folder (TvWatchNext); they go with their cards.
        folder.listFiles()?.filter { it.name !in names && !it.name.startsWith(TvWatchNextPlan.POSTER_PREFIX) }
            ?.forEach { it.delete() }
    }

    /** The app's one channel, made on first use and shown on the home screen (the app's default channel). */
    private fun channelId(helper: PreviewChannelHelper): Long {
        val known = prefs.getLong(CHANNEL, -1)
        if (known >= 0 && helper.getPreviewChannel(known) != null) return known
        val channel = PreviewChannel.Builder()
            .setDisplayName(context.getString(R.string.tv_channel_name))
            .setAppLinkIntentUri(Uri.parse("${TvLink.SCHEME}://home"))
            .setLogo(logo())
            .setInternalProviderId(CHANNEL)
            .build()
        val id = helper.publishDefaultChannel(channel)
        prefs.edit { putLong(CHANNEL, id) }
        return id
    }

    private fun logo(): Bitmap = requireNotNull(ContextCompat.getDrawable(context, R.mipmap.ic_launcher))
        .toBitmap(LOGO_PIXELS, LOGO_PIXELS)

    /** The memory's cover as a 1280 px JPEG in the app's folder, as a content URI the launcher may read. */
    private suspend fun cover(account: Account, memory: Memory): Uri? {
        val name = TvChannelPlan.coverName(memory)
        val file = File(folder, name)
        if (!file.isFile) {
            val request = ImageRequest.Builder(context)
                .data(
                    NextcloudPreviewRequest(
                        accountKey = account.id.value,
                        serverUrl = account.serverUrl,
                        fileId = memory.cover,
                        etag = memory.coverEtag,
                        size = PreviewSize.LARGE,
                        mimeFallback = false,
                    ),
                )
                .size(COVER_PIXELS)
                .allowHardware(false)
                .build()
            val bitmap = (imageLoader.get().execute(request) as? SuccessResult)?.image?.toBitmap() ?: return null
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        }
        return TvChannelArtProvider.uri(context, name)
    }

    /** Logged out: the channel and its covers go. */
    private suspend fun clear() = withContext(Dispatchers.IO) {
        val known = prefs.getLong(CHANNEL, -1)
        if (known >= 0) PreviewChannelHelper(context).deletePreviewChannel(known)
        prefs.edit { clear() }
        folder.deleteRecursively()
    }

    private companion object {
        const val TAG = "TvChannel"
        const val PREFS = "tv-channel"
        const val CHANNEL = "memories"
        const val PROGRAMS = "programs"
        const val FOLDER = "channel"
        const val COVER_PIXELS = 1280
        const val LOGO_PIXELS = 160
        const val JPEG_QUALITY = 85
        const val DEBOUNCE_MILLIS = 5_000L
    }
}
