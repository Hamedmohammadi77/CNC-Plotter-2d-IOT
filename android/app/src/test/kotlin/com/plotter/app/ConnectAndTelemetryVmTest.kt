package com.plotter.app

import com.plotter.app.ui.panels.connect.ConnectAction
import com.plotter.app.ui.panels.connect.ConnectViewModel
import com.plotter.app.ui.panels.connect.ConnectionPrefsSource
import com.plotter.app.ui.panels.telemetry.TelemetryBarAction
import com.plotter.app.ui.panels.telemetry.TelemetryBarViewModel
import com.plotter.protocol.SystemState
import com.plotter.simulator.VirtualEsp32Machine
import com.plotter.transport.ConnectionStatus
import com.plotter.transport.DiscoveredPlotter
import com.plotter.transport.FrameTapLogger
import com.plotter.transport.PlotterDiscovery
import com.plotter.transport.PlotterSessionManager
import com.plotter.transport.SavedConnectionConfig
import com.plotter.transport.SimulatorTransport
import com.plotter.transport.WifiSocketFactoryProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import javax.net.SocketFactory

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectAndTelemetryVmTest {
    private val testDispatcher = StandardTestDispatcher()

    private class FakePrefs : ConnectionPrefsSource {
        private val flow = MutableStateFlow(SavedConnectionConfig())
        override val configFlow: Flow<SavedConnectionConfig> = flow
        override suspend fun save(config: SavedConnectionConfig) {
            flow.value = config
        }
    }

    private class FakeWifiBinder : WifiSocketFactoryProvider {
        override fun wifiSocketFactory(): SocketFactory? = null
        override fun isWifiDirectBound(): Boolean = true
        override fun observeWifiBinding(): Flow<Boolean> = flowOf(true)
    }

    private class FakeDiscovery : PlotterDiscovery {
        override fun discover(): Flow<List<DiscoveredPlotter>> =
            flowOf(listOf(DiscoveredPlotter("cnc-plotter", "192.168.1.50", 8080)))
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun connectAndTelemetryViewModelsDriveSimulatorSessionAndEstop() = runTest(testDispatcher) {
        val sim = SimulatorTransport(VirtualEsp32Machine(), testDispatcher)
        val session = PlotterSessionManager(sim, sim, FrameTapLogger(), backgroundScope)
        val connectVm = ConnectViewModel(session, FakePrefs(), FakeWifiBinder(), FakeDiscovery())
        val barVm = TelemetryBarViewModel(session)
        val barCollectJob = backgroundScope.launch { barVm.state.collect {} }

        runCurrent()
        assertTrue(connectVm.state.value.wifiDirectBound)

        connectVm.onAction(ConnectAction.Connect)
        runCurrent()
        assertEquals(ConnectionStatus.Connected, connectVm.state.value.connectionStatus)
        assertEquals(SystemState.IDLE, barVm.state.value.systemState)

        barVm.onAction(TelemetryBarAction.EmergencyStop)
        runCurrent()
        assertEquals(SystemState.ESTOP_LATCH, barVm.state.value.systemState)

        barVm.onAction(TelemetryBarAction.ClearError)
        runCurrent()
        assertEquals(SystemState.IDLE, barVm.state.value.systemState)

        connectVm.onAction(ConnectAction.OnQrScanned("PLT1|192.168.4.1|8080|A8F4B92C11E03D7A9C44B20F6E81A5C3"))
        runCurrent()
        assertFalse(connectVm.state.value.useSimulator)
        assertEquals("192.168.4.1", connectVm.state.value.host)
        assertEquals("A8F4B92C11E03D7A9C44B20F6E81A5C3", connectVm.state.value.secretHex)

        barCollectJob.cancel()
        session.disconnect()
        runCurrent()
    }
}