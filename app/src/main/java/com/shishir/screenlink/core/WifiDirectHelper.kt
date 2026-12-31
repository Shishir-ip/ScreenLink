package com.shishir.screenlink.core

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Wi-Fi Direct path: receiver creates a group (becomes owner),
 * sender discovers + connects, then opens the same TCP link to the owner IP.
 */
class WifiDirectHelper(private val context: Context) {
    private val manager = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null
    private var receiver: BroadcastReceiver? = null

    val available: Boolean get() = manager != null
    val peers = MutableStateFlow<List<WifiP2pDevice>>(emptyList())
    val status = MutableStateFlow("")
    val ownerIp = MutableStateFlow<String?>(null)
    val groupFormed = MutableStateFlow(false)
    val isOwner = MutableStateFlow(false)
    val scanning = MutableStateFlow(false)

    @SuppressLint("MissingPermission")
    fun init() {
        if (manager == null || channel != null) return
        channel = manager!!.initialize(context, context.mainLooper, null)
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_DISCOVERY_CHANGED_ACTION)
        }
        receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                when (intent.action) {
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                        try {
                            manager!!.requestPeers(channel) { list ->
                                peers.value = list.deviceList.toList()
                            }
                        } catch (_: Exception) {}
                    }
                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                        try {
                            manager!!.requestConnectionInfo(channel) { info ->
                                if (info.groupFormed) {
                                    groupFormed.value = true
                                    isOwner.value = info.isGroupOwner
                                    ownerIp.value = info.groupOwnerAddress?.hostAddress
                                    status.value = if (info.isGroupOwner) "Group ready — waiting for sender"
                                    else "Connected to group"
                                } else {
                                    groupFormed.value = false
                                    ownerIp.value = null
                                    status.value = ""
                                }
                            }
                        } catch (_: Exception) {}
                    }
                    WifiP2pManager.WIFI_P2P_DISCOVERY_CHANGED_ACTION -> {
                        val state = intent.getIntExtra(WifiP2pManager.EXTRA_DISCOVERY_STATE, -1)
                        scanning.value = state == WifiP2pManager.WIFI_P2P_DISCOVERY_STARTED
                    }
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
    }

    @SuppressLint("MissingPermission")
    fun createGroup(onError: (String) -> Unit = {}) {
        init()
        val m = manager ?: return onError("Wi-Fi Direct not supported on this device")
        try {
            m.removeGroup(channel, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { doCreate(m, onError) }
                override fun onFailure(reason: Int) { doCreate(m, onError) }
            })
        } catch (_: Exception) { doCreate(m, onError) }
    }

    @SuppressLint("MissingPermission")
    private fun doCreate(m: WifiP2pManager, onError: (String) -> Unit) {
        try {
            m.createGroup(channel, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { status.value = "Group ready — waiting for sender" }
                override fun onFailure(reason: Int) { onError("Could not create group ($reason)") }
            })
        } catch (e: SecurityException) { onError("Nearby devices permission required") }
    }

    @SuppressLint("MissingPermission")
    fun discover(onError: (String) -> Unit = {}) {
        init()
        val m = manager ?: return onError("Wi-Fi Direct not supported on this device")
        try {
            m.discoverPeers(channel, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { status.value = "Scanning…" }
                override fun onFailure(reason: Int) { onError("Scan failed ($reason)") }
            })
        } catch (e: SecurityException) { onError("Nearby devices permission required") }
    }

    @SuppressLint("MissingPermission")
    fun connect(device: WifiP2pDevice, onError: (String) -> Unit = {}) {
        init()
        val m = manager ?: return
        val config = WifiP2pConfig.Builder()
            .setDeviceAddress(android.net.MacAddress.fromString(device.deviceAddress))
            .setGroupOperatingBand(WifiP2pConfig.GROUP_OWNER_BAND_AUTO)
            .build()
        try {
            m.connect(channel, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() { status.value = "Connecting to ${device.deviceName}…" }
                override fun onFailure(reason: Int) { onError("Connect failed ($reason)") }
            })
        } catch (e: SecurityException) { onError("Nearby devices permission required") }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        try { manager?.stopPeerDiscovery(channel, null) } catch (_: Exception) {}
        try { manager?.removeGroup(channel, null) } catch (_: Exception) {}
        peers.value = emptyList()
        groupFormed.value = false
        ownerIp.value = null
        status.value = ""
    }

    fun release() {
        stop()
        receiver?.let { try { context.unregisterReceiver(it) } catch (_: Exception) {} }
        receiver = null
        channel?.close()
        channel = null
    }
}
