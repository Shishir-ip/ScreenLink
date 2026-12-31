package com.shishir.screenlink.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.shishir.screenlink.SessionBus
import com.shishir.screenlink.core.NetUtils
import com.shishir.screenlink.core.Proto
import com.shishir.screenlink.core.QrUtils
import com.shishir.screenlink.data.Prefs
import com.shishir.screenlink.data.Quality
import com.shishir.screenlink.receiver.ReceiverService
import com.shishir.screenlink.receiver.ReceiverState
import com.shishir.screenlink.sender.SenderService
import com.shishir.screenlink.sender.SenderState
import com.shishir.screenlink.ui.QrScanDialog
import com.shishir.screenlink.ui.glass.GlassButton
import com.shishir.screenlink.ui.glass.GlassCard
import com.shishir.screenlink.ui.glass.GlassDialog
import com.shishir.screenlink.ui.glass.GlassIconButton
import com.shishir.screenlink.ui.glass.GlassSegmented
import com.shishir.screenlink.ui.glass.GlassSwitch
import com.shishir.screenlink.ui.glass.GlassTextField
import com.shishir.screenlink.ui.glass.capsule
import com.shishir.screenlink.ui.glass.liquidGlass
import com.shishir.screenlink.ui.glass.wobble
import com.shishir.screenlink.ui.theme.LocalGlass

private data class PendingConn(val host: String, val port: Int, val name: String)

@Composable
fun CastScreen(mode: Int, onMode: (Int) -> Unit, fullscreen: Boolean, onFullscreen: (Boolean) -> Unit) {
    val colors = LocalGlass.current.colors
    val recvState by SessionBus.receiver.state.collectAsState()
    val playerActive = mode == 1 && fullscreen && recvState is ReceiverState.Streaming

    if (playerActive) {
        PlayerView(onExit = { onFullscreen(false) })
        return
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Cast", style = MaterialTheme.typography.headlineMedium, color = colors.fg)
            GlassSegmented(
                options = listOf("Send screen", "Receive screen"),
                selected = mode,
                onSelect = onMode
            )
        }
        AnimatedContent(
            targetState = mode,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                val s = spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.9f, stiffness = 400f)
                (slideInHorizontally(s) { it / 4 * dir } + fadeIn())
                    .togetherWith(slideOutHorizontally(s) { -it / 4 * dir } + fadeOut())
            },
            label = "castMode"
        ) { m ->
            if (m == 0) SenderPanel() else ReceiverPanel(onFullscreen)
        }
    }
}

// ---------------------------------------------------------------- SENDER

@Composable
private fun SenderPanel() {
    val context = LocalContext.current
    val colors = LocalGlass.current.colors
    val state by SessionBus.sender.state.collectAsState()
    val stats by SessionBus.sender.stats.collectAsState()
    val audioActive by SessionBus.sender.audioActive.collectAsState()
    val devices by SessionBus.discovery.devices.collectAsState()
    val discovering by SessionBus.discovery.discovering.collectAsState()
    val peers by SessionBus.wifiDirect.peers.collectAsState()
    val wdStatus by SessionBus.wifiDirect.status.collectAsState()
    val groupFormed by SessionBus.wifiDirect.groupFormed.collectAsState()
    val isOwner by SessionBus.wifiDirect.isOwner.collectAsState()
    val ownerIp by SessionBus.wifiDirect.ownerIp.collectAsState()
    val quality by Prefs.quality.collectAsState()
    val gameMode by Prefs.gameMode.collectAsState()
    val adaptive by Prefs.adaptiveBitrate.collectAsState()

    var method by rememberSaveable { mutableIntStateOf(0) }
    var pinTarget by remember { mutableStateOf<PendingConn?>(null) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableIntStateOf(0) }
    var pinErrorMsg by remember { mutableStateOf("") }
    var showPin by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var manualHost by remember { mutableStateOf("") }
    var pendingProjection by remember { mutableStateOf<Pair<PendingConn, String>?>(null) }

    val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val pending = pendingProjection
        pendingProjection = null
        if (result.resultCode == Activity.RESULT_OK && result.data != null && pending != null) {
            val (conn, pin) = pending
            SenderService.start(context, result.resultCode, result.data!!, conn.host, conn.port, pin)
        }
    }

    fun requestStart(conn: PendingConn, pin: String) {
        pendingProjection = conn to pin
        val mpm = context.getSystemService(android.content.Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }

    // auto reconnect shortcut from Home
    LaunchedEffect(Unit) {
        if (SessionBus.pendingReconnect.value) {
            SessionBus.pendingReconnect.value = false
            val h = Prefs.lastHost.value
            if (h.isNotEmpty()) {
                requestStart(PendingConn(h, Prefs.lastPort.value, Prefs.lastName.value), Prefs.lastPin.value)
            }
        }
    }

    // observe connection result for the PIN dialog
    LaunchedEffect(state) {
        if (showPin) {
            when (val s = state) {
                is SenderState.Streaming -> { showPin = false; pinInput = "" }
                is SenderState.Error -> {
                    pinErrorMsg = s.message
                    pinError++
                }
                else -> {}
            }
        }
    }

    // nearby discovery while on Nearby tab and idle
    DisposableEffect(method, state is SenderState.Idle || state is SenderState.Error) {
        val idle = state is SenderState.Idle || state is SenderState.Error
        if (method == 0 && idle) SessionBus.discovery.startDiscovery()
        onDispose { SessionBus.discovery.stopDiscovery() }
    }

    // Wi-Fi Direct: when joined as client, open PIN dialog to owner
    LaunchedEffect(groupFormed, isOwner, ownerIp) {
        if (groupFormed && !isOwner && ownerIp != null) {
            pinTarget = PendingConn(ownerIp!!, Proto.PORT, "Wi-Fi Direct display")
            pinInput = ""
            showPin = true
        }
    }

    val nearbyPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) SessionBus.wifiDirect.discover()
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 150.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        when (val s = state) {
            is SenderState.Streaming -> {
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(44.dp).liquidGlass(CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Cast, null, tint = colors.fg)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Casting to ${s.name}", style = MaterialTheme.typography.titleLarge, color = colors.fg)
                            Text("${s.width}×${s.height} · ${stats.fps} fps · ${stats.kbps / 1000f} Mbps · ${stats.rttMs} ms",
                                style = MaterialTheme.typography.bodySmall, color = colors.muted)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (audioActive) InfoChip("Audio on")
                        InfoChip(if (gameMode) "Game mode · 60 fps" else "${quality.name.lowercase().replaceFirstChar { it.uppercase() }}")
                        InfoChip("Encrypted")
                    }
                    GlassButton(onClick = { SessionBus.sender.stop() }, prominent = true, modifier = Modifier.fillMaxWidth()) {
                        Text("Stop casting")
                    }
                }
            }
            is SenderState.Connecting, is SenderState.Reconnecting -> {
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        CircularProgressIndicator(color = colors.fg, strokeWidth = 2.5.dp, modifier = Modifier.size(26.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (s is SenderState.Connecting) "Connecting to ${s.name}…" else "Reconnecting to ${(s as SenderState.Reconnecting).name}…",
                                style = MaterialTheme.typography.titleMedium, color = colors.fg
                            )
                            Text("Keep both devices awake", style = MaterialTheme.typography.bodySmall, color = colors.muted)
                        }
                        GlassButton(onClick = { SessionBus.sender.stop() }) { Text("Cancel") }
                    }
                }
            }
            is SenderState.Error -> {
                GlassCard(Modifier.fillMaxWidth().wobble(1)) {
                    Text("Connection problem", style = MaterialTheme.typography.titleMedium, color = colors.fg)
                    Text(s.message, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(onClick = { SessionBus.sender.stop() }, modifier = Modifier.weight(1f)) { Text("Dismiss") }
                        if (Prefs.lastHost.value.isNotEmpty()) {
                            GlassButton(
                                onClick = {
                                    SessionBus.sender.stop()
                                    requestStart(
                                        PendingConn(Prefs.lastHost.value, Prefs.lastPort.value, Prefs.lastName.value),
                                        Prefs.lastPin.value
                                    )
                                },
                                prominent = true, modifier = Modifier.weight(1f)
                            ) { Text("Retry") }
                        }
                    }
                }
            }
            SenderState.Idle -> {
                GlassSegmented(
                    options = listOf("Nearby", "Direct", "QR", "Manual"),
                    selected = method,
                    onSelect = { method = it },
                    small = true
                )
                when (method) {
                    0 -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Receivers on this Wi-Fi", style = MaterialTheme.typography.titleMedium, color = colors.fg, modifier = Modifier.weight(1f))
                            GlassIconButton(onClick = { SessionBus.discovery.startDiscovery() }, size = 38.dp) {
                                Icon(Icons.Rounded.Refresh, "Refresh", tint = colors.fg, modifier = Modifier.size(18.dp))
                            }
                        }
                        if (devices.isEmpty()) {
                            GlassCard(Modifier.fillMaxWidth()) {
                                Text(
                                    if (discovering) "Searching…" else "No receivers found yet.",
                                    style = MaterialTheme.typography.titleMedium, color = colors.fg
                                )
                                Text(
                                    "Open ScreenLink → Receive on the other device, connected to the same Wi-Fi. Or try Direct / QR.",
                                    style = MaterialTheme.typography.bodyMedium, color = colors.muted
                                )
                            }
                        } else {
                            devices.forEach { d ->
                                DeviceRow(d.name, "${d.host}:${d.port}", Icons.Rounded.Wifi) {
                                    pinTarget = PendingConn(d.host, d.port, d.name)
                                    pinInput = ""
                                    showPin = true
                                }
                            }
                        }
                    }
                    1 -> {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text("Wi-Fi Direct", style = MaterialTheme.typography.titleMedium, color = colors.fg)
                            Text("No router needed. On the receiver tap “Wi-Fi Direct”, then scan here.",
                                style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                            if (wdStatus.isNotEmpty()) Text(wdStatus, style = MaterialTheme.typography.bodySmall, color = colors.faint)
                            GlassButton(
                                onClick = {
                                    val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
                                    if (ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED) {
                                        SessionBus.wifiDirect.discover()
                                    } else nearbyPermLauncher.launch(perm)
                                },
                                prominent = true, modifier = Modifier.fillMaxWidth()
                            ) { Text("Scan for devices") }
                        }
                        peers.forEach { p ->
                            DeviceRow(p.deviceName, p.deviceAddress, Icons.Rounded.WifiTethering) {
                                SessionBus.wifiDirect.connect(p)
                            }
                        }
                    }
                    2 -> {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text("Hotspot QR", style = MaterialTheme.typography.titleMedium, color = colors.fg)
                            Text("On the receiver tap “Hotspot QR”, then scan it here. Your phone joins its hotspot automatically — no internet used.",
                                style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                            GlassButton(onClick = { showScanner = true }, prominent = true, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.QrCodeScanner, null, Modifier.size(18.dp)); Text("Scan receiver QR")
                            }
                        }
                    }
                    else -> {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text("Manual address", style = MaterialTheme.typography.titleMedium, color = colors.fg)
                            Text("Enter the IP shown on the receiver's waiting screen.", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                            GlassTextField(manualHost, { manualHost = it }, "192.168.x.x")
                            GlassButton(
                                onClick = {
                                    val h = manualHost.trim()
                                    if (h.isNotEmpty()) {
                                        pinTarget = PendingConn(h, Proto.PORT, h)
                                        pinInput = ""
                                        showPin = true
                                    }
                                },
                                prominent = true, modifier = Modifier.fillMaxWidth()
                            ) { Text("Connect") }
                        }
                    }
                }

                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Quality", style = MaterialTheme.typography.titleMedium, color = colors.fg)
                    GlassSegmented(
                        options = listOf("Smooth", "Balanced", "Sharp"),
                        selected = quality.ordinal,
                        onSelect = { Prefs.setQuality(Quality.entries[it]) },
                        small = true
                    )
                    SettingRow("Game mode", "60 fps, tuned for minimum lag") {
                        GlassSwitch(gameMode, { Prefs.setBool("gameMode", it, Prefs.gameMode) })
                    }
                    SettingRow("Adaptive bitrate", "Lower quality automatically on weak Wi-Fi") {
                        GlassSwitch(adaptive, { Prefs.setBool("adaptiveBitrate", it, Prefs.adaptiveBitrate) })
                    }
                }
            }
        }
    }

    if (showPin && pinTarget != null) {
        val connecting = state is SenderState.Connecting
        GlassDialog(onDismiss = { if (!connecting) { showPin = false; SessionBus.sender.stop() } }) {
            Text("Enter pairing PIN", style = MaterialTheme.typography.titleLarge, color = colors.fg)
            Text("Shown on ${pinTarget!!.name}", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
            Column(Modifier.wobble(pinError)) {
                GlassTextField(
                    pinInput,
                    { if (it.length <= 4 && it.all { c -> c.isDigit() }) pinInput = it },
                    "4-digit PIN",
                    textStyle = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 8.sp, fontWeight = FontWeight.Bold)
                )
                if (pinErrorMsg.isNotEmpty()) {
                    Text(pinErrorMsg, style = MaterialTheme.typography.bodySmall, color = colors.fg, modifier = Modifier.padding(top = 6.dp))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                GlassButton(onClick = { showPin = false; SessionBus.sender.stop() }, modifier = Modifier.weight(1f), enabled = !connecting) { Text("Cancel") }
                GlassButton(
                    onClick = {
                        pinErrorMsg = ""
                        requestStart(pinTarget!!, pinInput)
                    },
                    prominent = true, modifier = Modifier.weight(1f), enabled = pinInput.length == 4 && !connecting
                ) {
                    if (connecting) CircularProgressIndicator(color = colors.bg, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    else Text("Connect")
                }
            }
        }
    }

    if (showScanner) {
        QrScanDialog(
            onResult = { text ->
                showScanner = false
                val info = QrUtils.parseJoinUri(text)
                if (info != null) {
                    SessionBus.hotspotJoiner.join(info.ssid, info.pass) {
                        pinTarget = PendingConn(info.host, info.port, "Hotspot receiver")
                        pinInput = ""
                        showPin = true
                    }
                }
            },
            onDismiss = { showScanner = false }
        )
    }
}

// ---------------------------------------------------------------- RECEIVER

@Composable
private fun ReceiverPanel(onFullscreen: (Boolean) -> Unit) {
    val context = LocalContext.current
    val colors = LocalGlass.current.colors
    val state by SessionBus.receiver.state.collectAsState()
    val stats by SessionBus.receiver.stats.collectAsState()
    val pin by Prefs.receiverPin.collectAsState()
    val deviceName by Prefs.deviceName.collectAsState()
    val discoverable by Prefs.discoverable.collectAsState()
    val hotspotInfo by SessionBus.hotspot.state.collectAsState()
    val hotspotStarting by SessionBus.hotspot.starting.collectAsState()
    val hotspotError by SessionBus.hotspot.error.collectAsState()
    val wdStatus by SessionBus.wifiDirect.status.collectAsState()
    val groupFormed by SessionBus.wifiDirect.groupFormed.collectAsState()

    var showHotspot by remember { mutableStateOf(false) }
    val ip = remember(state) { NetUtils.localIpv4() }

    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val wdPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) SessionBus.wifiDirect.createGroup()
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        ReceiverService.start(context)
    }

    LaunchedEffect(state) {
        if (state is ReceiverState.Streaming) onFullscreen(true)
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 150.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        when (val s = state) {
            is ReceiverState.Streaming -> {
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(44.dp).liquidGlass(CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.ScreenshotMonitor, null, tint = colors.fg)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Receiving from ${s.name}", style = MaterialTheme.typography.titleLarge, color = colors.fg)
                            Text("${stats.fps} fps · ${stats.kbps / 1000f} Mbps · ${stats.rttMs} ms",
                                style = MaterialTheme.typography.bodySmall, color = colors.muted)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(onClick = { onFullscreen(true) }, prominent = true, modifier = Modifier.weight(1f)) { Text("Open display") }
                        GlassButton(onClick = { SessionBus.receiver.stopSession() }, modifier = Modifier.weight(1f)) { Text("Stop") }
                    }
                }
            }
            else -> {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("PAIRING PIN", style = MaterialTheme.typography.labelSmall, color = colors.faint)
                    Text(
                        pin.chunked(1).joinToString(" "),
                        style = MaterialTheme.typography.displaySmall.copy(letterSpacing = 6.sp),
                        color = colors.fg
                    )
                    Text("$deviceName · ${ip ?: "no Wi-Fi"}:${Proto.PORT}", style = MaterialTheme.typography.bodySmall, color = colors.muted)
                    Text(
                        if (s is ReceiverState.Error) s.message else "Waiting for a sender… keep this screen open.",
                        style = MaterialTheme.typography.bodyMedium, color = colors.muted
                    )
                    SettingRow("Discoverable", "Appear in Nearby on the same Wi-Fi") {
                        GlassSwitch(discoverable, { Prefs.setBool("discoverable", it, Prefs.discoverable) })
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    GlassButton(onClick = { showHotspot = true }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.QrCode2, null, Modifier.size(18.dp)); Text("Hotspot QR")
                    }
                    GlassButton(
                        onClick = {
                            if (groupFormed) {
                                SessionBus.wifiDirect.stop()
                            } else {
                                val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
                                if (ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED) {
                                    SessionBus.wifiDirect.createGroup()
                                } else wdPermLauncher.launch(perm)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Router, null, Modifier.size(18.dp))
                        Text(if (groupFormed) "Stop Direct" else "Wi-Fi Direct")
                    }
                }
                if (wdStatus.isNotEmpty()) {
                    Text(wdStatus, style = MaterialTheme.typography.bodySmall, color = colors.faint)
                }

                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Three ways to connect", style = MaterialTheme.typography.titleMedium, color = colors.fg)
                    Text("1 · Same Wi-Fi — sender finds you under Nearby.\n2 · Wi-Fi Direct — no router, one tap on each device.\n3 · Hotspot QR — sender scans and joins your hotspot.",
                        style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                }
            }
        }
    }

    if (showHotspot) {
        LaunchedEffect(Unit) { SessionBus.hotspot.start() }
        GlassDialog(onDismiss = { showHotspot = false; SessionBus.hotspot.stop() }) {
            Text("Hotspot QR", style = MaterialTheme.typography.titleLarge, color = colors.fg)
            Text("Scan with the sender's QR option. Streaming uses no internet.", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
            when {
                hotspotInfo != null -> {
                    val info = hotspotInfo!!
                    val uri = QrUtils.buildJoinUri(info.ssid, info.password, info.ip, Proto.PORT)
                    val bmp = remember(uri) { QrUtils.generate(uri, 512, false) }
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Image(bmp.asImageBitmap(), "Join QR", Modifier.size(240.dp))
                    }
                    Text("Wi-Fi: ${info.ssid}", style = MaterialTheme.typography.bodyMedium, color = colors.fg)
                    Text("Password: ${info.password}", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                    Text("Address: ${info.ip}:${Proto.PORT}", style = MaterialTheme.typography.bodySmall, color = colors.faint)
                }
                hotspotError != null -> Text(hotspotError!!, style = MaterialTheme.typography.bodyMedium, color = colors.fg)
                else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = colors.fg, strokeWidth = 2.5.dp, modifier = Modifier.size(22.dp))
                    Text(if (hotspotStarting) "Starting hotspot…" else "Preparing…", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                }
            }
            GlassButton(onClick = { showHotspot = false; SessionBus.hotspot.stop() }, modifier = Modifier.fillMaxWidth()) { Text("Close") }
        }
    }
}

// ---------------------------------------------------------------- shared bits

@Composable
private fun DeviceRow(name: String, sub: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val colors = LocalGlass.current.colors
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .liquidGlass(capsule())
            .clickable(interaction, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = colors.fg, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, color = colors.fg, maxLines = 1)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = colors.muted, maxLines = 1)
        }
    }
}

@Composable
private fun InfoChip(label: String) {
    val colors = LocalGlass.current.colors
    Box(Modifier.liquidGlass(capsule(), withShadow = false).padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.muted)
    }
}

@Composable
internal fun SettingRow(title: String, subtitle: String?, control: @Composable () -> Unit) {
    val colors = LocalGlass.current.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.fg)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.muted)
        }
        Spacer(Modifier.width(12.dp))
        control()
    }
}
