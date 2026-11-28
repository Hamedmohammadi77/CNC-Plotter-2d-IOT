package com.plotter.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class ProtocolScaffoldTest {
    @Test
    fun frozenContractConstantsMatchV11() {
        assertEquals(1, ProtocolContract.PROTOCOL_VERSION)
        assertEquals(0xAA55, ProtocolContract.MAGIC_DOWNSTREAM)
        assertEquals(0xBB55, ProtocolContract.MAGIC_UPSTREAM)
        assertEquals(32, ProtocolContract.RING_BUFFER_CAPACITY)
    }
}