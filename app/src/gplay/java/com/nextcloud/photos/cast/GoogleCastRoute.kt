/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.cast

import android.content.Context
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.cast.Cast
import androidx.media3.cast.RemoteCastPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.nextcloud.photos.core.data.cast.CastDevice
import com.nextcloud.photos.core.data.cast.CastMedia
import com.nextcloud.photos.core.data.cast.CastRoute
import com.nextcloud.photos.core.data.cast.CastState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Chromecast through the Cast SDK (gplay, SPEC §7.2): devices are found with MediaRouter while a Cast button is on
 * screen, the session is the Cast framework's, and Media3's [RemoteCastPlayer] sends photos and videos to the Default
 * Media Receiver. Without Google Play services the state stays [CastState.Unsupported]. Main thread only.
 */
// Media3's cast player is marked unstable API.
@OptIn(UnstableApi::class)
@Singleton
class GoogleCastRoute @Inject constructor(@ApplicationContext private val context: Context) : CastRoute {
    private val supported = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) ==
        ConnectionResult.SUCCESS
    private val mutableState = MutableStateFlow(if (supported) CastState.NoDevices else CastState.Unsupported)
    override val state: StateFlow<CastState> = mutableState

    private var castContext: CastContext? = null
    private var loading = false
    private var selector: MediaRouteSelector? = null
    private var discoveries = 0
    private var player: RemoteCastPlayer? = null
    private val router: MediaRouter by lazy { MediaRouter.getInstance(context) }

    private val routerCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = update()

        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = update()

        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = update()
    }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) = update()

        override fun onSessionStarted(session: CastSession, sessionId: String) = update()

        override fun onSessionStartFailed(session: CastSession, error: Int) = update()

        override fun onSessionEnding(session: CastSession) = update()

        override fun onSessionEnded(session: CastSession, error: Int) = update()

        override fun onSessionResuming(session: CastSession, sessionId: String) = update()

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = update()

        override fun onSessionResumeFailed(session: CastSession, error: Int) = update()

        override fun onSessionSuspended(session: CastSession, reason: Int) = update()
    }

    override fun startDiscovery(): AutoCloseable {
        if (!supported) return AutoCloseable {}
        discoveries++
        withCastContext { listenToRoutes() }
        return AutoCloseable {
            discoveries--
            if (discoveries == 0) router.removeCallback(routerCallback)
        }
    }

    override fun connect(deviceId: String) {
        router.routes.firstOrNull { it.id == deviceId }?.select()
    }

    override fun disconnect() {
        castContext?.sessionManager?.endCurrentSession(true)
    }

    override fun deviceAddress(): InetAddress? = currentSession()?.castDevice?.inetAddress

    override fun show(media: CastMedia) {
        if (currentSession()?.isConnected != true) return
        val item = MediaItem.Builder()
            .setUri(media.url)
            .setMimeType(media.mimeType)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(media.title).build())
            .build()
        val cast = player ?: RemoteCastPlayer.Builder(context).build().also { player = it }
        cast.setMediaItem(item)
        cast.prepare()
        cast.playWhenReady = true
    }

    /** Loads the Cast framework once (it reads [CastOptions]), then runs [block]; a failure leaves Cast unsupported. */
    private fun withCastContext(block: (CastContext) -> Unit) {
        castContext?.let { return block(it) }
        if (loading) return
        loading = true
        val media3 = Cast.getSingletonInstance(context)
        if (media3.needsInitialization()) media3.initialize()
        CastContext.getSharedInstance(context, ContextCompat.getMainExecutor(context))
            .addOnSuccessListener { loaded ->
                castContext = loaded
                selector = loaded.mergedSelector
                loaded.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
                update()
                if (discoveries > 0) listenToRoutes()
            }
            .addOnFailureListener { mutableState.value = CastState.Unsupported }
    }

    private fun listenToRoutes() {
        val selector = selector ?: return
        if (discoveries == 0) return
        router.addCallback(selector, routerCallback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
        update()
    }

    private fun currentSession(): CastSession? = castContext?.sessionManager?.currentCastSession

    private fun update() {
        val session = currentSession()
        val name = session?.castDevice?.friendlyName.orEmpty()
        mutableState.value = when {
            !supported -> CastState.Unsupported
            session?.isConnected == true -> CastState.Connected(name, session.sessionId.orEmpty())
            session?.isConnecting == true -> CastState.Connecting(name)
            else -> devices().takeIf { it.isNotEmpty() }?.let { CastState.Available(it) } ?: CastState.NoDevices
        }
    }

    private fun devices(): List<CastDevice> {
        val selector = selector ?: return emptyList()
        return router.routes
            .filter { !it.isDefault && !it.isBluetooth && it.isEnabled && it.matchesSelector(selector) }
            .map { CastDevice(it.id, it.name, it.description) }
    }
}
