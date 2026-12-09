/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.cast

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.InetAddress

/** A TV or speaker with Chromecast found on the network. */
data class CastDevice(val id: String, val name: String, val description: String? = null)

/** Chromecast as the viewer's Cast button shows it (SPEC §7.2). */
sealed interface CastState {
    /** This build has no Cast (the generic / F-Droid flavor), or Google Play services are missing. */
    data object Unsupported : CastState

    /** Cast works, but no device was found on the network (yet): the button is hidden. */
    data object NoDevices : CastState

    /** Devices to cast to; none is connected. */
    data class Available(val devices: List<CastDevice>) : CastState

    data class Connecting(val device: String) : CastState

    /** Showing on [device]; [session] changes with every new connection. */
    data class Connected(val device: String, val session: String) : CastState
}

/** The button shows while a device can be chosen, or one is connected. */
val CastState.showsButton: Boolean
    get() = this is CastState.Available || this is CastState.Connecting || this is CastState.Connected

/** What the TV is asked to show: [url] is on the phone's own server (see [CastMediaServer]). */
data class CastMedia(val url: String, val mimeType: String, val title: String, val video: Boolean)

/**
 * The Cast SDK, in the gplay flavor only (Google Play services); the generic flavor has [NoCastRoute]. Called on the
 * main thread.
 */
interface CastRoute {
    val state: StateFlow<CastState>

    /** Looks for devices while a screen with a Cast button is shown; close the handle when it goes. */
    fun startDiscovery(): AutoCloseable

    fun connect(deviceId: String)

    /** Ends the session: the TV stops showing the photos. */
    fun disconnect()

    /** The connected device's address; the phone's server answers it only. */
    fun deviceAddress(): InetAddress?

    /** Replaces what the TV shows; videos play from the start. */
    fun show(media: CastMedia)
}

/** No Cast (generic / F-Droid flavor): no button, nothing is sent anywhere. */
object NoCastRoute : CastRoute {
    override val state: StateFlow<CastState> = MutableStateFlow(CastState.Unsupported)

    override fun startDiscovery(): AutoCloseable = AutoCloseable {}

    override fun connect(deviceId: String) = Unit

    override fun disconnect() = Unit

    override fun deviceAddress(): InetAddress? = null

    override fun show(media: CastMedia) = Unit
}
