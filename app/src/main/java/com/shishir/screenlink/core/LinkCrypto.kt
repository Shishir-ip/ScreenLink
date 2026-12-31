package com.shishir.screenlink.core

import android.util.Base64
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class AuthException(message: String) : Exception(message)

/**
 * ECDH (secp256r1) key agreement + HKDF-SHA256 key schedule.
 * The 4-digit PIN never crosses the wire: both sides prove knowledge of it
 * with an HMAC keyed by the ECDH-derived mac key, so captured handshakes
 * cannot be brute-forced offline.
 */
class LinkCrypto(isClient: Boolean, peerPubB64: String, saltB64: String, private val kp: KeyPair = newKeyPair()) {

    private val controlKey: ByteArray
    private val mediaKey: ByteArray
    private val macKey: ByteArray

    private var sendCounter = 0L
    private var recvCounter = 0L
    private var mediaSendCounter = 0L
    private var mediaRecvCounter = 0L

    private val dirTag = if (isClient) byteArrayOf(0x43, 0x4C, 0x4E, 0x54) else byteArrayOf(0x53, 0x52, 0x56, 0x52)
    private val peerTag = if (isClient) byteArrayOf(0x53, 0x52, 0x56, 0x52) else byteArrayOf(0x43, 0x4C, 0x4E, 0x54)

    val publicB64: String = Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP)

    init {
        val peerPub = decodePub(peerPubB64)
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(kp.private)
        ka.doPhase(peerPub, true)
        val secret = ka.generateSecret()
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val okm = hkdf(secret, salt, 96)
        controlKey = okm.copyOfRange(0, 32)
        mediaKey = okm.copyOfRange(32, 64)
        macKey = okm.copyOfRange(64, 96)
    }

    fun pinProof(pin: String): String =
        Base64.encodeToString(hmac(macKey, (dirTag.toString(Charsets.US_ASCII) + ":" + pin).toByteArray()), Base64.NO_WRAP)

    fun verifyPeerProof(pin: String, proofB64: String): Boolean {
        val expected = hmac(macKey, (peerTag.toString(Charsets.US_ASCII) + ":" + pin).toByteArray())
        val given = try { Base64.decode(proofB64, Base64.NO_WRAP) } catch (_: Exception) { return false }
        return constantTimeEquals(expected, given)
    }

    @Synchronized
    fun encryptControl(plain: ByteArray): ByteArray {
        val nonce = nonce(dirTag, sendCounter++)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(controlKey, "AES"), GCMParameterSpec(128, nonce))
        val ct = c.doFinal(plain)
        return nonce + ct
    }

    @Synchronized
    fun decryptControl(payload: ByteArray): ByteArray {
        val nonce = payload.copyOfRange(0, 12)
        val expected = nonce(peerTag, recvCounter++)
        if (!constantTimeEquals(nonce, expected)) throw AuthException("control nonce mismatch")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(controlKey, "AES"), GCMParameterSpec(128, nonce))
        return c.doFinal(payload, 12, payload.size - 12)
    }

    @Synchronized
    fun encryptMedia(plain: ByteArray): ByteArray {
        val iv = ByteArray(16)
        System.arraycopy(dirTag, 0, iv, 0, 4)
        putLong(iv, 4, mediaSendCounter++)
        val c = Cipher.getInstance("AES/CTR/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(mediaKey, "AES"), IvParameterSpec(iv))
        return iv + c.doFinal(plain)
    }

    @Synchronized
    fun decryptMedia(payload: ByteArray): ByteArray {
        val iv = payload.copyOfRange(0, 16)
        val expected = ByteArray(16)
        System.arraycopy(peerTag, 0, expected, 0, 4)
        putLong(expected, 4, mediaRecvCounter++)
        if (!constantTimeEquals(iv, expected)) throw AuthException("media iv mismatch")
        val c = Cipher.getInstance("AES/CTR/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(mediaKey, "AES"), IvParameterSpec(iv))
        return c.doFinal(payload, 16, payload.size - 16)
    }

    companion object {
        fun newKeyPair(): KeyPair =
            KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

        fun randomSalt(): String {
            val b = ByteArray(16); SecureRandom().nextBytes(b)
            return Base64.encodeToString(b, Base64.NO_WRAP)
        }

        private fun decodePub(b64: String): PublicKey =
            KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(b64, Base64.NO_WRAP)))

        private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
            Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

        private fun hkdf(ikm: ByteArray, salt: ByteArray, len: Int): ByteArray {
            val prk = hmac(salt, ikm)
            val out = ByteArray(len)
            var t = ByteArray(0)
            var pos = 0
            var i = 1
            while (pos < len) {
                t = hmac(prk, t + byteArrayOf(i.toByte()))
                val n = minOf(t.size, len - pos)
                System.arraycopy(t, 0, out, pos, n)
                pos += n; i++
            }
            return out
        }

        private fun nonce(tag: ByteArray, counter: Long): ByteArray {
            val n = ByteArray(12)
            System.arraycopy(tag, 0, n, 0, 4)
            putLong(n, 4, counter)
            return n
        }

        private fun putLong(dst: ByteArray, off: Int, v: Long) {
            for (i in 0..7) dst[off + i] = (v ushr (56 - 8 * i)).toByte()
        }

        private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
            if (a.size != b.size) return false
            var r = 0
            for (i in a.indices) r = r or (a[i].toInt() xor b[i].toInt())
            return r == 0
        }
    }
}
