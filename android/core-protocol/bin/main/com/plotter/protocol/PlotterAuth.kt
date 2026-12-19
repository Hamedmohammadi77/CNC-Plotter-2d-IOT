package com.plotter.protocol

import com.plotter.protocol.BinaryIo.allocateLe
import com.plotter.protocol.BinaryIo.putU32
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object PlotterAuth {
    const val SECRET_BYTES_LEN: Int = 16
    const val SECRET_HEX_LEN: Int = 32
    const val HTTP_AUTH_HEADER: String = "X-Plotter-Auth"
    private const val HMAC_ALGO: String = "HmacSHA256"
    private val HEX_CHARS: CharArray = "0123456789ABCDEF".toCharArray()

    fun parseHexSecret(hex: String): ByteArray? {
        if (hex.length != SECRET_HEX_LEN) return null
        val out = ByteArray(SECRET_BYTES_LEN)
        for (i in 0 until SECRET_BYTES_LEN) {
            val hi = hexDigit(hex[i * 2])
            val lo = hexDigit(hex[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    fun toHexUpper(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX_CHARS[v ushr 4]
            chars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(chars)
    }

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    fun constantTimeHexSecretEquals(providedHex: String, expectedSecret: ByteArray): Boolean {
        if (expectedSecret.size != SECRET_BYTES_LEN) return false
        val parsed = parseHexSecret(providedHex.trim()) ?: return false
        return MessageDigest.isEqual(parsed, expectedSecret)
    }

    fun computeHmac(secretBytes: ByteArray, serverChallenge: Long, clientNonce: Long): ByteArray {
        require(secretBytes.size == SECRET_BYTES_LEN)
        require(clientNonce in 0L..0xFFFFFFFFL)
        val message = allocateLe(12)
            .putLong(serverChallenge)
            .putU32(clientNonce)
            .array()
        val mac = Mac.getInstance(HMAC_ALGO)
        mac.init(SecretKeySpec(secretBytes, HMAC_ALGO))
        return mac.doFinal(message)
    }

    fun buildHandshake(
        secretBytes: ByteArray,
        serverChallenge: Long,
        clientNonce: Long
    ): AuthHandshakePayload = AuthHandshakePayload(
        clientNonce = clientNonce,
        hmacSha256 = computeHmac(secretBytes, serverChallenge, clientNonce)
    )

    fun verifyHandshake(
        secretBytes: ByteArray,
        serverChallenge: Long,
        payload: AuthHandshakePayload
    ): Boolean {
        if (secretBytes.size != SECRET_BYTES_LEN) return false
        val expected = computeHmac(secretBytes, serverChallenge, payload.clientNonce)
        return MessageDigest.isEqual(expected, payload.hmacSha256)
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}