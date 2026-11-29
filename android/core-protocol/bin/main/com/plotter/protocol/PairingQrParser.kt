package com.plotter.protocol

data class PairingQrData(
    val host: String,
    val port: Int,
    val secretHex: String,
    val secretBytes: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PairingQrData) return false
        return host == other.host &&
            port == other.port &&
            secretHex == other.secretHex &&
            secretBytes.contentEquals(other.secretBytes)
    }

    override fun hashCode(): Int {
        var result = host.hashCode()
        result = 31 * result + port
        result = 31 * result + secretHex.hashCode()
        result = 31 * result + secretBytes.contentHashCode()
        return result
    }
}

object PairingQrParser {
    private const val PREFIX: String = "PLT1"

    fun parse(raw: String): PairingQrData? {
        val parts = raw.trim().split('|')
        if (parts.size != 4 || parts[0] != PREFIX) return null
        val host = parts[1].trim()
        if (host.isEmpty() || host.any { it.isWhitespace() || it == '/' || it == '?' || it == '#' }) {
            return null
        }
        val port = parts[2].toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        val secretBytes = PlotterAuth.parseHexSecret(parts[3]) ?: return null
        return PairingQrData(host, port, PlotterAuth.toHexUpper(secretBytes), secretBytes)
    }

    fun format(host: String, port: Int, secretBytes: ByteArray): String {
        require(host.isNotBlank() && port in 1..65535 && secretBytes.size == PlotterAuth.SECRET_BYTES_LEN)
        return "$PREFIX|$host|$port|${PlotterAuth.toHexUpper(secretBytes)}"
    }
}