package com.plotter.protocol

object Crc8 {
    fun compute(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Byte {
        require(offset >= 0 && length >= 0 && offset + length <= data.size)
        var crc = 0
        val end = offset + length
        for (i in offset until end) {
            crc = crc xor (data[i].toInt() and 0xFF)
            repeat(8) {
                crc = if ((crc and 0x80) != 0) {
                    ((crc shl 1) xor 0x07) and 0xFF
                } else {
                    (crc shl 1) and 0xFF
                }
            }
        }
        return crc.toByte()
    }
}