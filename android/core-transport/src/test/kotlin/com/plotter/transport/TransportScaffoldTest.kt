package com.plotter.transport

import org.junit.Assert.assertEquals
import org.junit.Test

class TransportScaffoldTest {
    @Test
    fun softApDefaultsMatchSpec() {
        assertEquals("192.168.4.1", TransportModuleInfo.DEFAULT_SOFTAP_HOST)
        assertEquals(8080, TransportModuleInfo.DEFAULT_PORT)
    }
}