/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.slideshow

import android.service.dreams.DreamService
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import coil3.ImageLoader
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.tv.R
import com.nextcloud.photos.tv.images.LocalTvImages
import com.nextcloud.photos.tv.images.accountImages
import com.nextcloud.photos.tv.ui.TvMessage
import com.nextcloud.photos.tv.ui.TvTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * The screensaver (SPEC §9: "a family slideshow that keeps going"): the family slideshow's album, else the
 * favourites, else the newest photos, shuffled as the family slideshow and going on where it stopped. Only photos the
 * TV can load are shown; without an account it asks to log in.
 */
@AndroidEntryPoint
class TvDreamService : DreamService() {
    @Inject
    lateinit var accounts: AccountRepository

    @Inject
    lateinit var playlists: TvPlaylists

    @Inject
    lateinit var settings: TvSettingsStore

    @Inject
    lateinit var imageLoader: ImageLoader

    private val owner = DreamOwner()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        owner.start()
        window.decorView.setViewTreeLifecycleOwner(owner)
        window.decorView.setViewTreeSavedStateRegistryOwner(owner)
        setContentView(
            ComposeView(this).apply {
                setViewTreeLifecycleOwner(owner)
                setViewTreeSavedStateRegistryOwner(owner)
                setContent {
                    TvTheme {
                        val account by accounts.currentAccount.collectAsState(initial = null)
                        val current = account
                        if (current == null) {
                            TvMessage(stringResource(R.string.tv_dream_signed_out))
                        } else {
                            val images = remember(current.id) { accountImages(current, imageLoader) }
                            val slideshow by settings.settings.collectAsState()
                            val family = slideshow.familyAlbumId(current.id)
                            val source by produceState<TvSlideshowSource?>(null, current.id, family) {
                                value = playlists.screensaver(current, family)
                            }
                            CompositionLocalProvider(LocalTvImages provides images) {
                                source?.let {
                                    TvSlideshow(
                                        it,
                                        slideshow.intervalSeconds,
                                        clock = slideshow.showsClock,
                                        onStep = { step -> settings.familyPosition = step },
                                    )
                                }
                            }
                        }
                    }
                }
            },
        )
    }

    override fun onDetachedFromWindow() {
        owner.stop()
        super.onDetachedFromWindow()
    }

    /** Compose needs a lifecycle and saved state, which a DreamService does not have. */
    private class DreamOwner : SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)

        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

        fun start() {
            saved.performRestore(null)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }

        fun stop() = registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    }
}
