package com.plotter.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class ProtocolScaffoldTest {
    @Test
    fun contractConstantsMatchV2() {
        assertEquals(2, ProtocolContract.PROTOCOL_VERSION)
        assertEquals(0xAA55, ProtocolContract.MAGIC_DOWNSTREAM)
        assertEquals(0xBB55, ProtocolContract.MAGIC_UPSTREAM)
        assertEquals(32, ProtocolContract.RING_BUFFER_CAPACITY)
        assertEquals(64, ProtocolContract.AUTH_NONCE_WINDOW)
        assertEquals(200L, ProtocolContract.DEBUG_TELEM_INTERVAL_MS)
    }
}