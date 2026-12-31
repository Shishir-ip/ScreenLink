package com.shishir.screenlink.sender

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.util.Base64
import java.nio.ByteBuffer

/**
 * Captures device playback audio (Android 10+ AudioPlaybackCapture) and
 * encodes it to AAC-LC for forwarding. DRM-protected apps opt out by design.
 */
class AudioCapture(
    private val projection: MediaProjection,
    private val onConfig: (sampleRate: Int, channels: Int, csdB64: String) -> Unit,
    private val onFrame: (ptsUs: Long, data: ByteArray) -> Unit
) {
    private var record: AudioRecord? = null
    private var codec: MediaCodec? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    private val sampleRate = 48000
    private val channels = 2

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        return try {
            val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)
            val r = AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(config)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 4)
                .build()
            if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return false }
            record = r

            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, minBuf * 2)
            }
            val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            c.start()
            codec = c
            r.startRecording()
            running = true

            thread = Thread({
                val buf = ByteArray(minBuf)
                var totalSamples = 0L
                val info = MediaCodec.BufferInfo()
                var configSent = false
                try {
                    while (running) {
                        val n = r.read(buf, 0, buf.size)
                        if (n <= 0) continue
                        var off = 0
                        while (off < n && running) {
                            val inIdx = c.dequeueInputBuffer(10_000)
                            if (inIdx >= 0) {
                                val ib = c.getInputBuffer(inIdx)!!
                                val chunk = minOf(ib.capacity(), n - off)
                                ib.put(buf, off, chunk)
                                val pts = totalSamples * 1_000_000L / sampleRate
                                c.queueInputBuffer(inIdx, 0, chunk, pts, 0)
                                totalSamples += chunk / (2 * channels)
                                off += chunk
                            }
                        }
                        drain(c, info, configSent).also { configSent = it }
                    }
                } catch (_: Exception) {
                } finally {
                    try { r.stop() } catch (_: Exception) {}
                }
            }, "sl-audio").apply { isDaemon = true; start() }
            true
        } catch (_: Exception) {
            stop()
            false
        }
    }

    private fun drain(c: MediaCodec, info: MediaCodec.BufferInfo, configSent: Boolean): Boolean {
        var sent = configSent
        while (true) {
            val outIdx = c.dequeueOutputBuffer(info, 0)
            if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!sent) {
                    val f = c.outputFormat
                    val csd = f.getByteBuffer("csd-0")
                    if (csd != null) {
                        val b = ByteArray(csd.remaining()); csd.get(b)
                        onConfig(sampleRate, channels, Base64.encodeToString(b, Base64.NO_WRAP))
                        sent = true
                    }
                }
            } else if (outIdx >= 0) {
                if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    val ob = c.getOutputBuffer(outIdx)!!
                    val data = ByteArray(info.size)
                    ob.position(info.offset); ob.limit(info.offset + info.size)
                    ob.get(data)
                    onFrame(info.presentationTimeUs, data)
                }
                c.releaseOutputBuffer(outIdx, false)
            } else break
        }
        return sent
    }

    fun stop() {
        running = false
        try { thread?.join(300) } catch (_: Exception) {}
        thread = null
        try { record?.release() } catch (_: Exception) {}
        record = null
        try { codec?.stop() } catch (_: Exception) {}
        try { codec?.release() } catch (_: Exception) {}
        codec = null
    }
}
