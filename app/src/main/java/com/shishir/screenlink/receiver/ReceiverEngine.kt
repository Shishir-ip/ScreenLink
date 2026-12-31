package com.shishir.screenlink.receiver

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Base64
import android.view.Surface
import com.shishir.screenlink.core.LinkSession
import com.shishir.screenlink.core.Proto
import com.shishir.screenlink.data.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong

sealed class ReceiverState {
    data object Off : ReceiverState()
    data object Waiting : ReceiverState()
    data class Streaming(val name: String) : ReceiverState()
    data class Error(val message: String) : ReceiverState()
}

data class VideoSize(val width: Int, val height: Int, val rotation: Int)
data class ReceiverStats(val fps: Int = 0, val kbps: Int = 0, val rttMs: Int = 0)
data class PeekNotification(val id: Long, val title: String, val text: String, val at: Long)

class ReceiverEngine(private val context: Context) {
    val state = MutableStateFlow<ReceiverState>(ReceiverState.Off)
    val videoSize = MutableStateFlow(VideoSize(0, 0, 0))
    val stats = MutableStateFlow(ReceiverStats())
    val notifications = MutableStateFlow<List<PeekNotification>>(emptyList())
    val audioActive = MutableStateFlow(false)
    val surface = MutableStateFlow<Surface?>(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var session: LinkSession? = null
    @Volatile private var running = false

    private var videoDecoder: MediaCodec? = null
    private var pendingConfig: VideoSize? = null
    private var audioDecoder: MediaCodec? = null
    private var audioTrack: AudioTrack? = null
    private var audioCfg: Triple<Int, Int, ByteArray>? = null

    private val frameCount = AtomicLong(0)
    private val byteCount = AtomicLong(0)
    private var lastPingTs = 0L
    private var rttMs = 0
    private var notifSeq = 0L

    fun startServer() {
        if (running) return
        running = true
        state.value = ReceiverState.Waiting
        acceptThread = Thread({
            try {
                val server = ServerSocket(Proto.PORT)
                serverSocket = server
                while (running) {
                    val socket: Socket = try { server.accept() } catch (_: Exception) { break }
                    if (session != null && !session!!.isClosed) {
                        try { socket.close() } catch (_: Exception) {}
                        continue
                    }
                    handleClient(socket)
                }
            } catch (e: Exception) {
                if (running) state.value = ReceiverState.Error("Server failed: ${e.message}")
            }
        }, "sl-accept").apply { isDaemon = true; start() }

        scope.launch {
            // Engine owns Surface lifetime: release only after the decoder that
            // rendered into it has been released (avoids native use-after-free).
            var owned: Surface? = null
            surface.collect { s ->
                if (s == null) {
                    releaseVideoDecoder()
                    try { owned?.release() } catch (_: Exception) {}
                    owned = null
                } else {
                    pendingConfig?.let { configureVideoDecoder(it, s) }
                    val old = owned
                    owned = s
                    if (old != null && old != s) {
                        try { old.release() } catch (_: Exception) {}
                    }
                    session?.sendControl(JSONObject().put("t", "keyframe"))
                }
            }
        }
        scope.launch {
            while (running) {
                kotlinx.coroutines.delay(2000)
                val s = session ?: continue
                if (s.isClosed) continue
                val frames = frameCount.getAndSet(0)
                val bytes = byteCount.getAndSet(0)
                stats.value = ReceiverStats((frames / 2).toInt(), (bytes * 8 / 2000).toInt(), rttMs)
                s.sendControl(JSONObject().put("t", "stats")
                    .put("fps", (frames / 2).toInt()).put("kbps", (bytes * 8 / 2000).toInt()).put("rtt", rttMs))
                lastPingTs = System.currentTimeMillis()
                s.sendControl(JSONObject().put("t", "ping").put("ts", lastPingTs))
                // expire peek notifications
                val now = System.currentTimeMillis()
                notifications.value = notifications.value.filter { now - it.at < 5000 }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
            val b = wm.currentWindowMetrics.bounds
            val s = LinkSession.server(
                socket, Prefs.receiverPin.value, Prefs.deviceName.value, b.width(), b.height(),
                onControl = { msg -> handleControl(msg) },
                onVideo = { pts, flags, data -> onVideoFrame(pts, flags, data) },
                onAudio = { pts, data -> onAudioFrame(pts, data) },
                onClosed = { onSessionClosed() }
            )
            session = s
            state.value = ReceiverState.Streaming(s.peerName)
        } catch (e: Exception) {
            android.util.Log.w("SL-Receiver", "handshake failed: ${e.message}")
            try { socket.close() } catch (_: Exception) {}
            if (state.value !is ReceiverState.Streaming) state.value = ReceiverState.Waiting
        }
    }

    private fun onSessionClosed() {
        session = null
        releaseVideoDecoder()
        releaseAudio()
        videoSize.value = VideoSize(0, 0, 0)
        stats.value = ReceiverStats()
        audioActive.value = false
        if (running) state.value = ReceiverState.Waiting
    }

    private fun handleControl(msg: JSONObject) {
        when (msg.optString("t")) {
            "videoConfig" -> {
                val cfg = VideoSize(msg.optInt("w"), msg.optInt("h"), msg.optInt("rot"))
                pendingConfig = cfg
                videoSize.value = cfg
                val s = surface.value
                if (s != null) configureVideoDecoder(cfg, s)
            }
            "audioConfig" -> {
                val sr = msg.optInt("sr", 48000)
                val ch = msg.optInt("ch", 2)
                val csd = Base64.decode(msg.optString("csd", ""), Base64.NO_WRAP)
                audioCfg = Triple(sr, ch, csd)
                configureAudioDecoder(sr, ch, csd)
            }
            "pong" -> rttMs = (System.currentTimeMillis() - msg.optLong("ts")).toInt().coerceAtLeast(0)
            "notif" -> {
                val n = PeekNotification(
                    ++notifSeq, msg.optString("title"), msg.optString("text"), System.currentTimeMillis()
                )
                notifications.value = (notifications.value + n).takeLast(3)
            }
            "clip" -> {
                if (Prefs.clipboardSync.value) {
                    val v = msg.optString("v")
                    if (v.isNotEmpty()) {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        try { cm.setPrimaryClip(ClipData.newPlainText("ScreenLink", v)) } catch (_: Exception) {}
                    }
                }
            }
            "stop" -> { session?.close() }
        }
    }

    private fun configureVideoDecoder(cfg: VideoSize, s: Surface) {
        releaseVideoDecoder()
        if (cfg.width <= 0 || cfg.height <= 0) return
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, cfg.width, cfg.height)
            if (android.os.Build.VERSION.SDK_INT >= 30) format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            format.setInteger(MediaFormat.KEY_PRIORITY, 0)
            format.setFloat(MediaFormat.KEY_OPERATING_RATE, 60f)
            val d = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            d.setCallback(object : MediaCodec.Callback() {
                override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
                    inputQueue.poll()?.let { (pts, data) ->
                        try {
                            val buf = codec.getInputBuffer(index)!!
                            buf.put(data)
                            codec.queueInputBuffer(index, 0, data.size, pts, 0)
                        } catch (_: Exception) {}
                    } ?: run { freeInputs.offer(index) }
                }
                override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                    try { codec.releaseOutputBuffer(index, info.size > 0) } catch (_: Exception) {}
                }
                override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {}
                override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
                    val w = format.getInteger(MediaFormat.KEY_WIDTH)
                    val h = format.getInteger(MediaFormat.KEY_HEIGHT)
                    videoSize.value = VideoSize(w, h, videoSize.value.rotation)
                }
            })
            d.configure(format, s, null, 0)
            d.start()
            videoDecoder = d
        } catch (_: Exception) {}
    }

    private val freeInputs = java.util.concurrent.ConcurrentLinkedQueue<Int>()
    private val inputQueue = java.util.concurrent.ConcurrentLinkedQueue<Pair<Long, ByteArray>>()

    private fun onVideoFrame(pts: Long, flags: Int, data: ByteArray) {
        frameCount.incrementAndGet()
        byteCount.addAndGet(data.size.toLong())
        val d = videoDecoder ?: return
        val idx = freeInputs.poll()
        if (idx != null) {
            try {
                val buf = d.getInputBuffer(idx) ?: return
                buf.clear()
                buf.put(data)
                d.queueInputBuffer(idx, 0, data.size, pts, 0)
            } catch (_: Exception) {}
        } else {
            if (inputQueue.size < 8) inputQueue.offer(pts to data)
        }
    }

    private fun releaseVideoDecoder() {
        freeInputs.clear()
        inputQueue.clear()
        try { videoDecoder?.stop() } catch (_: Exception) {}
        try { videoDecoder?.release() } catch (_: Exception) {}
        videoDecoder = null
    }

    private fun configureAudioDecoder(sr: Int, ch: Int, csd: ByteArray) {
        releaseAudio()
        try {
            val minBuf = AudioTrack.getMinBufferSize(
                sr,
                if (ch == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(if (ch == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            audioTrack = track

            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sr, ch)
            format.setByteBuffer("csd-0", ByteBuffer.wrap(csd))
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            val d = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            d.setCallback(object : MediaCodec.Callback() {
                override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
                    audioInputQueue.poll()?.let { (pts, data) ->
                        try {
                            val buf = codec.getInputBuffer(index)!!
                            buf.put(data)
                            codec.queueInputBuffer(index, 0, data.size, pts, 0)
                        } catch (_: Exception) {}
                    } ?: audioFreeInputs.offer(index)
                }
                override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                    try {
                        if (info.size > 0) {
                            val buf = codec.getOutputBuffer(index)!!
                            val pcm = ByteArray(info.size)
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            buf.get(pcm)
                            audioTrack?.write(pcm, 0, pcm.size)
                        }
                    } catch (_: Exception) {} finally {
                        try { codec.releaseOutputBuffer(index, false) } catch (_: Exception) {}
                    }
                }
                override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {}
                override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {}
            })
            d.configure(format, null, null, 0)
            d.start()
            audioDecoder = d
            audioActive.value = true
        } catch (_: Exception) {}
    }

    private val audioFreeInputs = java.util.concurrent.ConcurrentLinkedQueue<Int>()
    private val audioInputQueue = java.util.concurrent.ConcurrentLinkedQueue<Pair<Long, ByteArray>>()

    private fun onAudioFrame(pts: Long, data: ByteArray) {
        val d = audioDecoder ?: return
        val idx = audioFreeInputs.poll()
        if (idx != null) {
            try {
                val buf = d.getInputBuffer(idx) ?: return
                buf.clear(); buf.put(data)
                d.queueInputBuffer(idx, 0, data.size, pts, 0)
            } catch (_: Exception) {}
        } else {
            if (audioInputQueue.size < 16) audioInputQueue.offer(pts to data)
        }
    }

    private fun releaseAudio() {
        audioFreeInputs.clear(); audioInputQueue.clear()
        try { audioDecoder?.stop() } catch (_: Exception) {}
        try { audioDecoder?.release() } catch (_: Exception) {}
        audioDecoder = null
        try { audioTrack?.stop() } catch (_: Exception) {}
        try { audioTrack?.release() } catch (_: Exception) {}
        audioTrack = null
        audioActive.value = false
    }

    // ---- back-channel senders ----
    fun sendTouch(action: String, x: Float, y: Float, id: Int = 0) {
        session?.sendControl(JSONObject().put("t", "touch").put("a", action).put("x", x).put("y", y).put("id", id))
    }
    fun sendKey(key: String) { session?.sendControl(JSONObject().put("t", "key").put("k", key)) }
    fun sendText(text: String) { session?.sendControl(JSONObject().put("t", "text").put("v", text)) }
    fun requestClipboard() { session?.sendControl(JSONObject().put("t", "clip_get")) }
    fun sendClipboard(v: String) { session?.sendControl(JSONObject().put("t", "clip_set").put("v", v)) }
    fun requestKeyframe() { session?.sendControl(JSONObject().put("t", "keyframe")) }

    fun stopSession() {
        try { session?.sendControl(JSONObject().put("t", "stop")) } catch (_: Exception) {}
        session?.close()
        session = null
    }

    fun stopServer() {
        running = false
        stopSession()
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        releaseVideoDecoder()
        releaseAudio()
        state.value = ReceiverState.Off
    }
}
