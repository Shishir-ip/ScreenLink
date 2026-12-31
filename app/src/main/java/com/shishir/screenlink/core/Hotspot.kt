package com.shishir.screenlink.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow

data class HotspotInfo(val ssid: String, val password: String, val ip: String)

/** Receiver side: system LocalOnlyHotspot (no root, app-managed). */
class HotspotHelper(private val context: Context) {
    private val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    val state = MutableStateFlow<HotspotInfo?>(null)
    val error = MutableStateFlow<String?>(null)
    val starting = MutableStateFlow(false)

    fun start() {
        if (reservation != null || starting.value) return
        starting.value = true
        error.value = null
        try {
            wifi.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(r: WifiManager.LocalOnlyHotspotReservation) {
                    reservation = r
                    starting.value = false
                    val ssid: String
                    val pass: String
                    if (Build.VERSION.SDK_INT >= 30) {
                        val cfg = r.softApConfiguration
                        ssid = cfg.ssid ?: "ScreenLink"
                        pass = cfg.passphrase ?: ""
                    } else {
                        @Suppress("DEPRECATION")
                        val cfg = r.wifiConfiguration
                        ssid = cfg?.SSID?.trim('"') ?: "ScreenLink"
                        pass = cfg?.preSharedKey?.trim('"') ?: ""
                    }
                    // interface comes up slightly after callback
                    Handler(Looper.getMainLooper()).postDelayed({
                        val ip = NetUtils.hotspotIpv4()
                        if (ip != null) state.value = HotspotInfo(ssid, pass, ip)
                        else error.value = "Hotspot started but no IP found"
                    }, 800)
                }

                override fun onFailed(reason: Int) {
                    starting.value = false
                    error.value = when (reason) {
                        ERROR_NO_CHANNEL -> "No Wi-Fi channel available"
                        ERROR_INCOMPATIBLE_MODE -> "Hotspot incompatible with current Wi-Fi mode"
                        ERROR_TETHERING_DISALLOWED -> "Hotspot is blocked on this device"
                        else -> "Hotspot failed ($reason)"
                    }
                }

                override fun onStopped() {
                    reservation = null
                    state.value = null
                    starting.value = false
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            starting.value = false
            error.value = e.message ?: "Hotspot unavailable"
        }
    }

    fun stop() {
        try { reservation?.close() } catch (_: Exception) {}
        reservation = null
        state.value = null
        starting.value = false
    }
}

/** Sender side: join the receiver's hotspot QR network and route app traffic through it. */
class HotspotJoiner(private val context: Context) {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var callback: ConnectivityManager.NetworkCallback? = null

    val joined = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

    fun join(ssid: String, pass: String, onReady: () -> Unit) {
        leave()
        error.value = null
        try {
            val specifier = WifiNetworkSpecifier.Builder()
                .setSsid(ssid)
                .setWpa2Passphrase(pass)
                .build()
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(specifier)
                .build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    cm.bindProcessToNetwork(network)
                    joined.value = true
                    onReady()
                }
                override fun onUnavailable() {
                    error.value = "Could not join hotspot"
                    joined.value = false
                }
                override fun onLost(network: Network) {
                    joined.value = false
                    cm.bindProcessToNetwork(null)
                }
            }
            callback = cb
            cm.requestNetwork(request, cb)
        } catch (e: Exception) {
            error.value = e.message ?: "Join failed"
        }
    }

    fun leave() {
        callback?.let { try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {} }
        callback = null
        cm.bindProcessToNetwork(null)
        joined.value = false
    }
}
