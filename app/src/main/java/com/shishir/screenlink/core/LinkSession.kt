package com.shishir.screenlink.core

import android.util.Base64
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One TCP connection carrying three multiplexed, encrypted streams:
 * control (JSON / AES-GCM), video and audio (AES-CTR).
 * Handshake: ECDH hello -> PIN HMAC proof -> framed encrypted traffic.
 */
class LinkSession private constructor(
    val socket: Socket,
    val peerName: String,
    val peerHello: JSONObject,
    private val crypto: LinkCrypto,
    private val onControl: (JSONObject) -> Unit,
    private val onVideo: (ptsUs: Long, flags: Int, data: ByteArray) -> Unit,
    private val onAudio: (ptsUs: Long, data: ByteArray) -> Unit,
    private val onClosed: (Exception?) -> Unit
) {
    private val input = DataInputStream(BufferedInputStream(socket.getInputStream(), 256 * 1024))
    private val output = DataOutputStream(socket.getOutputStream().buffered(256 * 1024))
    private val queue = LinkedBlockingQueue<ByteArray>()
    private val closed = AtomicBoolean(false)
    private val poison = ByteArray(0)

    @Volatile var closedByPeer = false; private set

    private val writer = Thread({
        try {
            while (!closed.get()) {
                val frame = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                if (frame === poison) break
                output.write(frame)
                output.flush()
            }
        } catch (e: Exception) {
            android.util.Log.w("SL-Link", "writer ended: ${e.javaClass.simpleName}: ${e.message}")
            close(e)
        }
    }, "sl-writer").apply { isDaemon = true; start() }

    private val reader = Thread({
        var err: Exception? = null
        try {
            while (!closed.get()) {
                val type = input.readByte()
                val len = input.readInt()
                if (len <= 0 || len > 16 * 1024 * 1024) throw IllegalStateException("bad frame len $len")
                val payload = ByteArray(len)
                input.readFully(payload)
                when (type) {
                    Proto.TYPE_CONTROL -> {
                        val json = JSONObject(String(crypto.decryptControl(payload)))
                        onControl(json)
                    }
                    Proto.TYPE_VIDEO -> {
                        val plain = crypto.decryptMedia(payload)
                        val bb = ByteBuffer.wrap(plain)
                        val pts = bb.long
                        val flags = bb.int
                        val data = ByteArray(plain.size - 12)
                        bb.get(data)
                        onVideo(pts, flags, data)
                    }
                    Proto.TYPE_AUDIO -> {
                        val plain = crypto.decryptMedia(payload)
                        val bb = ByteBuffer.wrap(plain)
                        val pts = bb.long
                        val data = ByteArray(plain.size - 8)
                        bb.get(data)
                        onAudio(pts, data)
                    }
                }
            }
        } catch (e: Exception) {
            err = e
            closedByPeer = true
            android.util.Log.w("SL-Link", "reader ended: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            close(err)
        }
    }, "sl-reader").apply { isDaemon = true; start() }

    // Encrypt + enqueue must be one atomic step: video (codec thread) and audio
    // (record thread) share the CTR counter, and queue order must match counter
    // order or the peer's IV/nonce check fails and the session drops.
    fun sendControl(msg: JSONObject) {
        if (closed.get()) return
        try {
            val payload = msg.toString().toByteArray()
            synchronized(crypto) { queue.offer(frame(Proto.TYPE_CONTROL, crypto.encryptControl(payload))) }
        } catch (_: Exception) { close(null) }
    }

    fun sendVideo(ptsUs: Long, flags: Int, data: ByteArray) {
        if (closed.get()) return
        try {
            val plain = ByteBuffer.allocate(12 + data.size).putLong(ptsUs).putInt(flags).put(data).array()
            synchronized(crypto) { queue.offer(frame(Proto.TYPE_VIDEO, crypto.encryptMedia(plain))) }
        } catch (_: Exception) { close(null) }
    }

    fun sendAudio(ptsUs: Long, data: ByteArray) {
        if (closed.get()) return
        try {
            val plain = ByteBuffer.allocate(8 + data.size).putLong(ptsUs).put(data).array()
            synchronized(crypto) { queue.offer(frame(Proto.TYPE_AUDIO, crypto.encryptMedia(plain))) }
        } catch (_: Exception) { close(null) }
    }

    val isClosed get() = closed.get()

    fun close(err: Exception? = null) {
        if (!closed.compareAndSet(false, true)) return
        android.util.Log.w("SL-Link", "session close (peer=$peerName, err=${err?.message})", err)
        try { socket.close() } catch (_: Exception) {}
        queue.offer(poison)
        onClosed(err)
    }

    private fun frame(type: Byte, payload: ByteArray): ByteArray =
        ByteBuffer.allocate(5 + payload.size).put(type).putInt(payload.size).put(payload).array()

    companion object {
        private fun writeLine(socket: Socket, json: JSONObject) {
            socket.getOutputStream().write((json.toString() + "\n").toByteArray())
            socket.getOutputStream().flush()
        }

        private fun readLine(socket: Socket): JSONObject {
            val buf = StringBuilder()
            val ins = socket.getInputStream()
            while (true) {
                val c = ins.read()
                if (c == -1) throw AuthException("connection closed during handshake")
                if (c == '\n'.code) break
                buf.append(c.toChar())
                if (buf.length > 64 * 1024) throw AuthException("handshake too large")
            }
            return JSONObject(buf.toString())
        }

        fun client(
            socket: Socket, pin: String, deviceName: String,
            screenW: Int, screenH: Int,
            onControl: (JSONObject) -> Unit,
            onVideo: (Long, Int, ByteArray) -> Unit,
            onAudio: (Long, ByteArray) -> Unit,
            onClosed: (Exception?) -> Unit
        ): LinkSession {
            socket.tcpNoDelay = true
            socket.soTimeout = 15000
            val kp = LinkCrypto.newKeyPair()
            val pubB64 = Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP)
            writeLine(socket, JSONObject().put("t", "hello").put("name", deviceName)
                .put("pub", pubB64).put("ver", Proto.VERSION).put("w", screenW).put("h", screenH))
            val hello = readLine(socket)
            if (hello.optString("t") == "err") throw AuthException(hello.optString("msg", "rejected"))
            val salt = hello.getString("salt")
            val c = LinkCrypto(true, hello.getString("pub"), salt, kp)
            writeLine(socket, JSONObject().put("t", "auth").put("proof", c.pinProof(pin)))
            val auth = readLine(socket)
            if (auth.optString("t") != "auth_ok") throw AuthException(auth.optString("msg", "Wrong PIN"))
            if (!c.verifyPeerProof(pin, auth.getString("proof"))) throw AuthException("peer proof invalid")
            socket.soTimeout = 0
            return LinkSession(socket, hello.optString("name", "Receiver"), hello, c, onControl, onVideo, onAudio, onClosed)
        }

        fun server(
            socket: Socket, pin: String, deviceName: String,
            screenW: Int, screenH: Int,
            onControl: (JSONObject) -> Unit,
            onVideo: (Long, Int, ByteArray) -> Unit,
            onAudio: (Long, ByteArray) -> Unit,
            onClosed: (Exception?) -> Unit
        ): LinkSession {
            socket.tcpNoDelay = true
            socket.soTimeout = 15000
            val hello = readLine(socket)
            if (hello.optString("t") != "hello") throw AuthException("bad hello")
            val salt = LinkCrypto.randomSalt()
            val kp = LinkCrypto.newKeyPair()
            val pubB64 = Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP)
            writeLine(socket, JSONObject().put("t", "hello").put("name", deviceName)
                .put("pub", pubB64).put("salt", salt).put("ver", Proto.VERSION)
                .put("w", screenW).put("h", screenH))
            val c = LinkCrypto(false, hello.getString("pub"), salt, kp)
            val auth = readLine(socket)
            if (auth.optString("t") != "auth" || !c.verifyPeerProof(pin, auth.optString("proof"))) {
                writeLine(socket, JSONObject().put("t", "err").put("msg", "Wrong PIN"))
                throw AuthException("Wrong PIN")
            }
            writeLine(socket, JSONObject().put("t", "auth_ok").put("proof", c.pinProof(pin)))
            socket.soTimeout = 0
            return LinkSession(socket, hello.optString("name", "Sender"), hello, c, onControl, onVideo, onAudio, onClosed)
        }
    }
}
