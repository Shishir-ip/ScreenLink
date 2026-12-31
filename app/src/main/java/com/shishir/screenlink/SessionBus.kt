package com.shishir.screenlink

import android.content.Context
import com.shishir.screenlink.core.DiscoveryHelper
import com.shishir.screenlink.core.HotspotHelper
import com.shishir.screenlink.core.HotspotJoiner
import com.shishir.screenlink.core.WifiDirectHelper
import com.shishir.screenlink.receiver.ReceiverEngine
import com.shishir.screenlink.sender.SenderEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

object SessionBus {
    lateinit var app: Context; private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val sender by lazy { SenderEngine(app) }
    val receiver by lazy { ReceiverEngine(app) }
    val discovery by lazy { DiscoveryHelper(app) }
    val wifiDirect by lazy { WifiDirectHelper(app) }
    val hotspot by lazy { HotspotHelper(app) }
    val hotspotJoiner by lazy { HotspotJoiner(app) }

    val clipboardCache = MutableStateFlow<String?>(null)
    val pendingClipboard = MutableStateFlow<String?>(null)
    val pendingReconnect = MutableStateFlow(false)

    fun init(context: Context) {
        app = context.applicationContext
    }
}
