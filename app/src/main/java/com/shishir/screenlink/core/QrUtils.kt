package com.shishir.screenlink.core

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter

object QrUtils {
    fun generate(content: String, sizePx: Int, dark: Boolean): Bitmap {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val fg = if (dark) Color.WHITE else Color.BLACK
        val bg = if (dark) Color.BLACK else Color.WHITE
        for (x in 0 until sizePx) for (y in 0 until sizePx) {
            bmp.setPixel(x, y, if (matrix[x, y]) fg else bg)
        }
        return bmp
    }

    /** Decode a QR from a camera YUV frame (NV21 / YUV_420_888 luminance plane). */
    fun decodeYuv(data: ByteArray, width: Int, height: Int): String? {
        return try {
            val source = PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false)
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val reader = MultiFormatReader().apply {
                setHints(mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)))
            }
            reader.decodeWithState(bitmap).text
        } catch (_: Exception) { null }
    }

    /** screenlink://join?ssid=..&pass=..&host=..&port=.. */
    fun buildJoinUri(ssid: String, pass: String, host: String, port: Int): String =
        "screenlink://join?ssid=${java.net.URLEncoder.encode(ssid, "UTF-8")}" +
            "&pass=${java.net.URLEncoder.encode(pass, "UTF-8")}" +
            "&host=$host&port=$port"

    data class JoinInfo(val ssid: String, val pass: String, val host: String, val port: Int)

    fun parseJoinUri(text: String): JoinInfo? {
        if (!text.startsWith("screenlink://join")) return null
        return try {
            val q = text.substringAfter('?').split('&').associate {
                val k = it.substringBefore('='); val v = it.substringAfter('=', "")
                k to java.net.URLDecoder.decode(v, "UTF-8")
            }
            JoinInfo(q["ssid"] ?: return null, q["pass"] ?: "", q["host"] ?: return null, q["port"]?.toIntOrNull() ?: Proto.PORT)
        } catch (_: Exception) { null }
    }
}
