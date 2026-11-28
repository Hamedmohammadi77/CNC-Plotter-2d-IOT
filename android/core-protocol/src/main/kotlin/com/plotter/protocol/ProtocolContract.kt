package com.plotter.protocol

object ProtocolContract {
    const val PROTOCOL_VERSION: Int = 1
    const val MAGIC_DOWNSTREAM: Int = 0xAA55
    const val MAGIC_UPSTREAM: Int = 0xBB55
    const val RING_BUFFER_CAPACITY: Int = 32
    const val DEFAULT_PORT: Int = 8080
}