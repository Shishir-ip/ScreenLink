package com.shishir.screenlink.sender

import android.content.Context
import android.graphics.Path
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import com.shishir.screenlink.core.LinkSession
import com.shishir.screenlink.core.Proto
import com.shishir.screenlink.data.Prefs
import com.shishir.screenlink.data.Quality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket

sealed class SenderState {
    data object Idle : SenderState()
    data class Connecting(val name: String) : SenderState()
    data class Streaming(val name: String, val width: Int, val height: Int) : SenderState()
    data class Reconnecting(val name: String) : SenderState()
    data class Error(val message: String) : SenderState()
}

data class SenderStats(val fps: Int = 0, val kbps: Int = 0, val rttMs: Int = 0)

class SenderEngine(private val context: Context) {
    val state = MutableStateFlow<SenderState>(SenderState.Idle)
    val stats = MutableStateFlow(SenderStats())
    val audioActive = MutableStateFlow(false)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: LinkSession? = null
    private var projection: MediaProjection? = null
    private var encoder: ScreenEncoder? = null
    private var audio: AudioCapture? = null
    private var codecThread: HandlerThread? = null
    private var codecHandler: Handler? = null
    private var reconnectJob: Job? = null
    @Volatile private var intentionalStop = false
    @Volatile private var lastRotation = -1
    private var captureW = 0
    private var captureH = 0
    private var peerLongEdge = 1920
    private var targetBitrate = 8_000_000
    private var emaKbps = 0f

    private val gesturePaths = HashMap<Int, Path>()
    private val gestureStart = HashMap<Int, Long>()
    private var gestureDownTime = 0L

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) return
            if (!Prefs.rotationSync.value) return
            val rot = currentRotation()
            if (lastRotation != -1 && rot != lastRotation && encoder != null) {
                lastRotation = rot
                codecHandler?.post { restartCapture() }
            }
        }
    }

    fun start(host: String, port: Int, pin: String, proj: MediaProjection) {
        intentionalStop = false
        projection = proj
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stop() }
        }, null)
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        dm.registerDisplayListener(displayListener, null)
        state.value = SenderState.Connecting(host)
        connect(host, port, pin)
    }

    private fun connect(host: String, port: Int, pin: String) {
        scope.launch {
            try {
                val socket = Socket()
                socket.connect(InetSocketAddress(host, port), 6000)
                val (sw, sh) = screenSize()
                val s = LinkSession.client(
                    socket, pin, Prefs.deviceName.value, sw, sh,
                    onControl = { msg -> handleControl(msg) },
                    onVideo = { _, _, _ -> },
                    onAudio = { _, _ -> },
                    onClosed = { err -> onSessionClosed(err) }
                )
                session = s
                peerLongEdge = maxOf(s.peerHello.optInt("w", 1920), s.peerHello.optInt("h", 1920))
                    .coerceIn(720, 2560)
                Prefs.rememberDevice(host, port, s.peerName, pin)
                reconnectJob?.cancel()
                try {
                    startCapture()
                } catch (ce: Exception) {
                    // Capture/encoder failure is not a network problem — reconnecting cannot fix it.
                    session = null
                    try { s.close() } catch (_: Exception) {}
                    reconnectJob?.cancel()
                    state.value = SenderState.Error("Screen encoder failed: ${ce.message}")
                    cleanup()
                    return@launch
                }
                state.value = SenderState.Streaming(s.peerName, captureW, captureH)
                lastRotation = currentRotation()
            } catch (e: Exception) {
                if (intentionalStop) return@launch
                val msg = e.message ?: "Connection failed"
                if (Prefs.autoReconnect.value && projection != null && session != null) {
                    scheduleReconnect(host, port, pin)
                } else {
                    state.value = SenderState.Error(msg)
                    cleanup()
                }
            }
        }
    }

    private fun onSessionClosed(err: Exception?) {
        val s = session ?: return
        session = null
        if (intentionalStop) return
        if (Prefs.autoReconnect.value && projection != null) {
            state.value = SenderState.Reconnecting(s.peerName)
            val host = Prefs.lastHost.value; val port = Prefs.lastPort.value; val pin = Prefs.lastPin.value
            scheduleReconnect(host, port, pin)
        } else {
            state.value = SenderState.Error("Connection lost")
            cleanup()
            stop()
        }
    }

    private fun scheduleReconnect(host: String, port: Int, pin: String) {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            var attempts = 0
            while (!intentionalStop && attempts < 40 && projection != null) {
                delay(3000)
                if (intentionalStop) break
                try {
                    val socket = Socket()
                    socket.connect(InetSocketAddress(host, port), 5000)
                    val (sw, sh) = screenSize()
                    val s = LinkSession.client(
                        socket, pin, Prefs.deviceName.value, sw, sh,
                        onControl = { msg -> handleControl(msg) },
                        onVideo = { _, _, _ -> },
                        onAudio = { _, _ -> },
                        onClosed = { e -> onSessionClosed(e) }
                    )
                    session = s
                    try {
                        if (encoder == null) startCapture() else encoder?.requestKeyframe()
                    } catch (ce: Exception) {
                        // Capture failure cannot be fixed by reconnecting (single-use projection token).
                        session = null
                        try { s.close() } catch (_: Exception) {}
                        state.value = SenderState.Error("Screen encoder failed: ${ce.message}")
                        cleanup()
                        return@launch
                    }
                    sendVideoConfig()
                    state.value = SenderState.Streaming(s.peerName, captureW, captureH)
                    return@launch
                } catch (e: Exception) {
                    android.util.Log.w("SL-Sender", "reconnect attempt $attempts failed: ${e.message}")
                    attempts++
                }
            }
            if (!intentionalStop) {
                state.value = SenderState.Error("Could not reconnect")
                stop()
            }
        }
    }

    private fun startCapture() {
        stopCapture()
        val (sw, sh) = screenSize()
        val cap = minOf(1920, peerLongEdge)
        val scale = minOf(1f, cap.toFloat() / maxOf(sw, sh))
        captureW = ((sw * scale).toInt() / 2) * 2
        captureH = ((sh * scale).toInt() / 2) * 2
        val fps = if (Prefs.gameMode.value) 60 else 30
        targetBitrate = when (Prefs.quality.value) {
            Quality.SMOOTH -> 4_000_000
            Quality.BALANCED -> 8_000_000
            Quality.SHARP -> 14_000_000
        }
        if (Prefs.gameMode.value) targetBitrate = maxOf(targetBitrate, 10_000_000)
        emaKbps = targetBitrate / 1000f

        val thread = HandlerThread("sl-codec").apply { start() }
        codecThread = thread
        val handler = Handler(thread.looper)
        codecHandler = handler

        val metrics = context.resources.displayMetrics
        val enc = ScreenEncoder(
            projection!!, captureW, captureH, metrics.densityDpi, fps, targetBitrate, handler,
            onFrame = { pts, flags, data -> session?.sendVideo(pts, flags, data) }
        )
        enc.start()
        encoder = enc

        if (Prefs.audioForward.value) {
            val a = AudioCapture(
                projection!!,
                onConfig = { sr, ch, csd ->
                    session?.sendControl(JSONObject().put("t", "audioConfig")
                        .put("sr", sr).put("ch", ch).put("csd", csd))
                },
                onFrame = { pts, data -> session?.sendAudio(pts, data) }
            )
            audioActive.value = a.start()
            audio = a
        }
        sendVideoConfig()
    }

    private fun restartCapture() {
        // Rotation / quality change: swap the encoder but keep the original
        // VirtualDisplay (single-use projection token) and the audio capture.
        val old = encoder ?: return
        val vd = old.display ?: return
        val handler = codecHandler ?: return
        val (sw, sh) = screenSize()
        val cap = minOf(1920, peerLongEdge)
        val scale = minOf(1f, cap.toFloat() / maxOf(sw, sh))
        captureW = ((sw * scale).toInt() / 2) * 2
        captureH = ((sh * scale).toInt() / 2) * 2
        val fps = if (Prefs.gameMode.value) 60 else 30
        targetBitrate = when (Prefs.quality.value) {
            Quality.SMOOTH -> 4_000_000
            Quality.BALANCED -> 8_000_000
            Quality.SHARP -> 14_000_000
        }
        if (Prefs.gameMode.value) targetBitrate = maxOf(targetBitrate, 10_000_000)
        val enc = ScreenEncoder(
            null, captureW, captureH, context.resources.displayMetrics.densityDpi, fps, targetBitrate, handler,
            onFrame = { pts, flags, data -> session?.sendVideo(pts, flags, data) },
            existingDisplay = vd
        )
        try {
            enc.start()
        } catch (_: Exception) {
            // Swap failed — keep the previous encoder running.
            try { enc.stop(keepDisplay = true) } catch (_: Exception) {}
            return
        }
        encoder = enc
        old.stop(keepDisplay = true)
        sendVideoConfig()
        enc.requestKeyframe()
        val name = (state.value as? SenderState.Streaming)?.name
            ?: (state.value as? SenderState.Reconnecting)?.name ?: ""
        state.value = SenderState.Streaming(name, captureW, captureH)
    }

    private fun stopCapture() {
        audio?.stop(); audio = null; audioActive.value = false
        encoder?.stop(); encoder = null
        codecThread?.quitSafely(); codecThread = null; codecHandler = null
    }

    private fun sendVideoConfig() {
        session?.sendControl(JSONObject().put("t", "videoConfig")
            .put("w", captureW).put("h", captureH).put("rot", currentRotation()))
    }

    private fun handleControl(msg: JSONObject) {
        when (msg.optString("t")) {
            "ping" -> session?.sendControl(JSONObject().put("t", "pong").put("ts", msg.optLong("ts")))
            "stats" -> {
                val kbps = msg.optInt("kbps")
                val fps = msg.optInt("fps")
                stats.value = SenderStats(fps, kbps, msg.optInt("rtt"))
                if (Prefs.adaptiveBitrate.value && !Prefs.gameMode.value && kbps > 0) {
                    emaKbps = if (emaKbps == 0f) kbps.toFloat() else emaKbps * 0.7f + kbps * 0.3f
                    val target = (emaKbps * 800).toInt().coerceIn(1_500_000, targetBitrate)
                    encoder?.setBitrate(target)
                }
            }
            "keyframe" -> encoder?.requestKeyframe()
            "touch" -> handleTouch(msg)
            "key" -> TouchAccessibilityService.instance?.global(msg.optString("k"))
            "text" -> TouchAccessibilityService.instance?.inputText(msg.optString("v"))
            "clip_get" -> {
                val v = com.shishir.screenlink.SessionBus.clipboardCache.value
                if (v != null) session?.sendControl(JSONObject().put("t", "clip").put("v", v))
            }
            "clip_set" -> com.shishir.screenlink.SessionBus.pendingClipboard.value = msg.optString("v")
            "stop" -> stop()
            "quality" -> {
                val q = Quality.valueOf(msg.optString("q", "BALANCED"))
                Prefs.setQuality(q)
                codecHandler?.post { restartCapture() }
            }
        }
    }

    private fun handleTouch(msg: JSONObject) {
        if (!Prefs.remoteTouch.value) return
        val svc = TouchAccessibilityService.instance ?: return
        val (sw, sh) = screenSize()
        val a = msg.optString("a")
        val id = msg.optInt("id", 0)
        val x = (msg.optDouble("x").toFloat() * sw).coerceIn(0f, sw.toFloat() - 1)
        val y = (msg.optDouble("y").toFloat() * sh).coerceIn(0f, sh.toFloat() - 1)
        val now = System.currentTimeMillis()
        when (a) {
            "down" -> {
                if (gesturePaths.isEmpty()) gestureDownTime = now
                gesturePaths[id] = Path().apply { moveTo(x, y) }
                gestureStart[id] = now
            }
            "move" -> gesturePaths[id]?.lineTo(x, y)
            "up", "cancel" -> {
                gesturePaths[id]?.lineTo(x, y)
                val start = gestureStart.remove(id) ?: now
                val path = gesturePaths.remove(id)
                if (gesturePaths.isEmpty() && path != null) {
                    val duration = (now - gestureDownTime).coerceIn(30, 1500)
                    svc.dispatchStroke(path, start, duration)
                } else if (path != null) {
                    // multi-touch: dispatch this stroke; remaining pointers follow on their up
                    svc.dispatchStroke(path, start, (now - start).coerceIn(30, 1500))
                }
            }
        }
    }

    fun onNotification(title: String, text: String, pkg: String, id: Int) {
        if (!Prefs.notifPeek.value) return
        session?.sendControl(JSONObject().put("t", "notif")
            .put("title", title).put("text", text).put("pkg", pkg).put("id", id))
    }

    fun sendClipboard(v: String) {
        if (!Prefs.clipboardSync.value) return
        session?.sendControl(JSONObject().put("t", "clip").put("v", v))
    }

    fun applyQualityLive() {
        if (encoder != null) codecHandler?.post { restartCapture() }
    }

    fun stop() {
        intentionalStop = true
        reconnectJob?.cancel()
        try { session?.sendControl(JSONObject().put("t", "stop")) } catch (_: Exception) {}
        session?.close()
        session = null
        cleanup()
        state.value = SenderState.Idle
    }

    private fun cleanup() {
        stopCapture()
        try {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            dm.unregisterDisplayListener(displayListener)
        } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        gesturePaths.clear(); gestureStart.clear()
        stats.value = SenderStats()
    }

    private fun screenSize(): Pair<Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val b = wm.currentWindowMetrics.bounds
        return b.width() to b.height()
    }

    private fun currentRotation(): Int {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        return wm.defaultDisplay.rotation
    }
}
