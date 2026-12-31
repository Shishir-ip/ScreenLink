package com.shishir.screenlink.sender

import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Bundle
import android.os.Handler
import android.view.Surface
import java.nio.ByteBuffer

/**
 * Low-latency H.264 surface encoder fed by a MediaProjection VirtualDisplay.
 */
class ScreenEncoder(
    private val projection: MediaProjection?,
    val width: Int,
    val height: Int,
    private val dpi: Int,
    private val fps: Int,
    private var bitrate: Int,
    private val handler: Handler,
    private val onFrame: (ptsUs: Long, flags: Int, data: ByteArray) -> Unit,
    // Android 14+ MediaProjection tokens are single-use: a VirtualDisplay cannot
    // be recreated after release. Rotation/quality changes therefore reuse the
    // original display via resize() + setSurface() instead of creating a new one.
    private val existingDisplay: VirtualDisplay? = null
) {
    private var codec: MediaCodec? = null
    private var surface: Surface? = null
    private var virtualDisplay: VirtualDisplay? = null
    val display: VirtualDisplay? get() = virtualDisplay
    // SPS/PPS captured from the codec-config buffer; prepended to every keyframe
    // so the receiver can join at any IDR. Portable replacement for
    // KEY_PREPEND_HEADER_TO_SYNC_FRAMES, which many encoders reject.
    private var csd: ByteArray? = null

    fun start() {
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        c.setCallback(object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {}
            override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                try {
                    if (info.size > 0) {
                        val buf: ByteBuffer = codec.getOutputBuffer(index) ?: return
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        val data = ByteArray(info.size)
                        buf.get(data)
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            csd = data
                        } else {
                            val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                            val out = if (key) {
                                val header = csd
                                if (header != null) header + data else data
                            } else data
                            onFrame(info.presentationTimeUs, if (key) 1 else 0, out)
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    try { codec.releaseOutputBuffer(index, false) } catch (_: Exception) {}
                }
            }
            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {}
            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
                try {
                    val b = format.getByteBuffer("csd-0") ?: return
                    val a = ByteArray(b.remaining()); b.get(a); csd = a
                } catch (_: Exception) {}
            }
        }, handler)
        try {
            c.configure(buildFormat(full = true), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        } catch (_: Exception) {
            // Some encoders reject optional low-latency keys — retry with the safe baseline.
            c.configure(buildFormat(full = false), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
        surface = c.createInputSurface()
        c.start()
        codec = c
        val vd = existingDisplay
        if (vd != null) {
            virtualDisplay = vd
            vd.resize(width, height, dpi)
            vd.setSurface(surface)
        } else {
            virtualDisplay = projection!!.createVirtualDisplay(
                "ScreenLink", width, height, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                surface, null, handler
            )
        }
    }

    private fun buildFormat(full: Boolean): MediaFormat =
        MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            if (full) {
                setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
                setInteger(MediaFormat.KEY_PRIORITY, 0)
                setFloat(MediaFormat.KEY_OPERATING_RATE, fps.toFloat())
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    setInteger(MediaFormat.KEY_LATENCY, 0)
                }
            }
        }

    fun setBitrate(bps: Int) {
        bitrate = bps
        try {
            codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bps) })
        } catch (_: Exception) {}
    }

    fun requestKeyframe() {
        try {
            codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        } catch (_: Exception) {}
    }

    fun stop(keepDisplay: Boolean = false) {
        if (!keepDisplay) {
            try { virtualDisplay?.release() } catch (_: Exception) {}
        }
        virtualDisplay = null
        try { codec?.stop() } catch (_: Exception) {}
        try { codec?.release() } catch (_: Exception) {}
        codec = null
        try { surface?.release() } catch (_: Exception) {}
        surface = null
    }
}
