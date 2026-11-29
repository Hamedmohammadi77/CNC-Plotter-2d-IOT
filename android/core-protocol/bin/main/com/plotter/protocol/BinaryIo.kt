package com.plotter.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object BinaryIo {
    fun allocateLe(size: Int): ByteBuffer =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    fun wrapLe(bytes: ByteArray): ByteBuffer =
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    fun ByteBuffer.getU8(): Int = get().toInt() and 0xFF

    fun ByteBuffer.putU8(value: Int): ByteBuffer {
        require(value in 0..0xFF)
        return put(value.toByte())
    }

    fun ByteBuffer.getU16(): Int = short.toInt() and 0xFFFF

    fun ByteBuffer.putU16(value: Int): ByteBuffer {
        require(value in 0..0xFFFF)
        return putShort(value.toShort())
    }

    fun ByteBuffer.getU32(): Long = int.toLong() and 0xFFFFFFFFL

    fun ByteBuffer.putU32(value: Long): ByteBuffer {
        require(value in 0L..0xFFFFFFFFL)
        return putInt(value.toInt())
    }

    fun ByteBuffer.getBytes(length: Int): ByteArray =
        ByteArray(length).also { get(it) }

    fun ByteBuffer.putCString(value: String, totalBytes: Int): ByteBuffer {
        val raw = value.toByteArray(Charsets.UTF_8)
        require(raw.size < totalBytes)
        put(raw)
        repeat(totalBytes - raw.size) { put(0) }
        return this
    }

    fun ByteBuffer.getCString(totalBytes: Int): String {
        val raw = getBytes(totalBytes)
        val nulIndex = raw.indexOf(0)
        val length = if (nulIndex == -1) totalBytes else nulIndex
        return String(raw, 0, length, Charsets.UTF_8)
    }
}