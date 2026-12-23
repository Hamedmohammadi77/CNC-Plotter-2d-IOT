package com.plotter.protocol

enum class CalCorner {
    TL, TR, BL, BR;
    companion object { fun fromCode(code: String): CalCorner? = entries.firstOrNull { it.name == code } }
}

data class CalibrationQrData(val corner: CalCorner, val spanWidthMm: Int, val spanHeightMm: Int)

object CalibrationQrParser {
    private const val PREFIX = "CAL"
    fun parse(raw: String): CalibrationQrData? {
        val parts = raw.trim().split('|')
        if (parts.size != 3 || parts[0] != PREFIX) return null
        val corner = CalCorner.fromCode(parts[1].trim().uppercase()) ?: return null
        val dims = parts[2].trim().lowercase().split('x')
        if (dims.size != 2) return null
        val w = dims[0].toIntOrNull() ?: return null
        val h = dims[1].toIntOrNull() ?: return null
        if (w !in 10..1000 || h !in 10..1000) return null
        return CalibrationQrData(corner, w, h)
    }
    fun format(corner: CalCorner, spanWidthMm: Int, spanHeightMm: Int): String {
        require(spanWidthMm in 10..1000 && spanHeightMm in 10..1000)
        return "$PREFIX|${corner.name}|${spanWidthMm}x${spanHeightMm}"
    }
}