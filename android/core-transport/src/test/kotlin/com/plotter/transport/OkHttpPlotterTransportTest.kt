package com.plotter.transport

import app.cash.turbine.test
import com.plotter.protocol.DownstreamMessage
import com.plotter.protocol.MessageCodec
import com.plotter.protocol.PingPayload
import com.plotter.protocol.PlotterAuth
import com.plotter.protocol.PltFileMetaDto
import com.plotter.protocol.PongPayload
import com.plotter.protocol.UpstreamMessage
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class OkHttpPlotterTransportTest {
    private lateinit var server: MockWebServer
    private lateinit var transport: OkHttpPlotterTransport

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        transport = OkHttpPlotterTransport()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun getDeviceInfoDecodesEsp32Json() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"name":"cnc-plotter","fw_version":131072,"protocol_version":2,"boot_id":77,"auth_required":true,"paired":true,"wifi_mode":0,"ip":"192.168.4.1","free_heap":220000,"fs_free_bytes":900000}""")
                .build()
        )
        val target = PlotterTarget(server.hostName, server.port)
        val result = transport.getDeviceInfo(target)
        assertTrue(result is HttpResult.Success)
        val info = (result as HttpResult.Success).data
        assertEquals("cnc-plotter", info.name)
        assertEquals(2, info.protocolVersion)
        assertTrue(info.paired)
        assertEquals(77L, info.bootId)
        assertTrue(info.authRequired)

        val req = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals("/api/info", req.target)
    }

    @Test
    fun fileEndpointsSendAuthHeaderAndParse401() = runTest {
        server.enqueue(MockResponse.Builder().code(401).body("""{"error":"unauthorized"}""").build())
        server.enqueue(MockResponse.Builder().code(200).body("""{"ok":true}""").build())

        val secret = "A8F4B92C11E03D7A9C44B20F6E81A5C3"
        val unauthTarget = PlotterTarget(server.hostName, server.port, secretHex = null)
        val fail = transport.listFiles(unauthTarget)
        assertTrue(fail is HttpResult.Failure)
        assertEquals(401, (fail as HttpResult.Failure).statusCode)
        assertEquals("unauthorized", fail.message)

        val payload = byteArrayOf(0x50, 0x4C, 0x54, 0x31, 0x02, 0x00)
        val authTarget = PlotterTarget(server.hostName, server.port, secretHex = secret)
        val ok = transport.uploadFile(authTarget, "box.plt", payload)
        assertTrue(ok is HttpResult.Success)

        server.takeRequest(2, TimeUnit.SECONDS)
        val uploadReq = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals("/api/files?name=box.plt", uploadReq.target)
        assertEquals(secret, uploadReq.headers[PlotterAuth.HTTP_AUTH_HEADER])
        assertArrayEquals(payload, uploadReq.body?.toByteArray())
    }

    @Test
    fun metaUploadListWithMetaAndGotoEndpointsSendExpectedRequests() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body("""{"ok":true}""").build())
        server.enqueue(MockResponse.Builder().code(200).body("""[{"name":"box.plt","size":73,"packets":3,"bounds_x":5000,"bounds_y":5000,"meta":{"title":"Box","tags":["cal"],"engine_id":"diag_square","score":0.9}}]""").build())
        server.enqueue(MockResponse.Builder().code(200).body("""{"ok":true}""").build())

        val target = PlotterTarget(server.hostName, server.port, secretHex = "A8F4B92C11E03D7A9C44B20F6E81A5C3")
        assertTrue(transport.uploadFileMeta(target, "box.plt", PltFileMetaDto("Box", listOf("cal"), "diag_square", 0.9f)) is HttpResult.Success)
        val listed = transport.listFiles(target, includeMeta = true) as HttpResult.Success
        assertEquals("Box", listed.data.single().meta?.title)
        assertTrue(transport.gotoMm(target, 40.5f, 60.25f) is HttpResult.Success)

        assertEquals("/api/files/meta?name=box.plt", server.takeRequest(2, TimeUnit.SECONDS)!!.target)
        assertEquals("/api/files?meta=1", server.takeRequest(2, TimeUnit.SECONDS)!!.target)
        assertEquals("/api/goto?x=40.50&y=60.25", server.takeRequest(2, TimeUnit.SECONDS)!!.target)
    }

    @Test
    fun webSocketSessionExchangesBinaryFrames() = runTest {
        val pongBytes = MessageCodec.encode(UpstreamMessage.Pong(PongPayload(9L, 123L, 456L)))
        server.enqueue(
            MockResponse.Builder()
                .webSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                            webSocket.send(pongBytes.toByteString(0, pongBytes.size))
                            webSocket.close(1000, "done")
                        }
                    }
                )
                .build()
        )

        val target = PlotterTarget(server.hostName, server.port)
        val pingBytes = MessageCodec.encode(DownstreamMessage.Ping(PingPayload(9L, 123L)))
        transport.openSession(target).test {
            assertEquals(TransportEvent.Opened, awaitItem())
            assertTrue(transport.sendBinary(pingBytes))
            val msg = awaitItem() as TransportEvent.BinaryMessage
            assertArrayEquals(pongBytes, msg.bytes)
            assertEquals(TransportEvent.Closed(1000, "done"), awaitItem())
            awaitComplete()
        }
    }
}