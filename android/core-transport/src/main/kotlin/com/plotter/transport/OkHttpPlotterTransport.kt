package com.plotter.transport

import com.plotter.protocol.ApiErrorDto
import com.plotter.protocol.DeviceInfoDto
import com.plotter.protocol.PlotterAuth
import com.plotter.protocol.PlotterJson
import com.plotter.protocol.PltFileEntryDto
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

class OkHttpPlotterTransport(
    private val baseClient: OkHttpClient = defaultClient(),
    private val wifiProvider: WifiSocketFactoryProvider? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : PlotterTransport {
    private val activeSocket = AtomicReference<WebSocket?>(null)

    override fun openSession(target: PlotterTarget): Flow<TransportEvent> = callbackFlow {
        val device = target as? PlotterTarget.RealDevice
        if (device == null) {
            trySend(TransportEvent.Failure("Expected RealDevice target"))
            close()
            return@callbackFlow
        }

        val client = resolveClient()
        val request = Request.Builder()
            .url("ws://${device.host}:${device.port}/ws")
            .build()

        val ws = client.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    trySend(TransportEvent.Opened)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    trySend(TransportEvent.BinaryMessage(bytes.toByteArray()))
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, reason)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    activeSocket.compareAndSet(webSocket, null)
                    trySend(TransportEvent.Closed(code, reason))
                    close()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    activeSocket.compareAndSet(webSocket, null)
                    trySend(TransportEvent.Failure(t.message ?: "WebSocket failure"))
                    close()
                }
            }
        )
        activeSocket.getAndSet(ws)?.close(1000, "replaced")

        awaitClose {
            activeSocket.compareAndSet(ws, null)
            ws.close(1000, "client_close")
        }
    }

    override suspend fun sendBinary(bytes: ByteArray): Boolean = withContext(ioDispatcher) {
        activeSocket.get()?.send(bytes.toByteString(0, bytes.size)) == true
    }

    override suspend fun closeSession() = withContext(ioDispatcher) {
        activeSocket.getAndSet(null)?.close(1000, "client_close")
        Unit
    }

    override suspend fun getDeviceInfo(target: PlotterTarget): HttpResult<DeviceInfoDto> {
        val device = target as? PlotterTarget.RealDevice
            ?: return HttpResult.Failure(null, "Expected RealDevice target")
        val req = Request.Builder()
            .url("http://${device.host}:${device.port}/api/info")
            .get()
            .build()
        return executeJson(req) {
            PlotterJson.instance.decodeFromString(DeviceInfoDto.serializer(), it)
        }
    }

    override suspend fun listFiles(target: PlotterTarget): HttpResult<List<PltFileEntryDto>> {
        val device = target as? PlotterTarget.RealDevice
            ?: return HttpResult.Failure(null, "Expected RealDevice target")
        val req = Request.Builder()
            .url("http://${device.host}:${device.port}/api/files")
            .applyAuth(device.secretHex)
            .get()
            .build()
        return executeJson(req) {
            PlotterJson.instance.decodeFromString(ListSerializer(PltFileEntryDto.serializer()), it)
        }
    }

    override suspend fun uploadFile(
        target: PlotterTarget,
        name: String,
        pltBytes: ByteArray
    ): HttpResult<Unit> {
        val device = target as? PlotterTarget.RealDevice
            ?: return HttpResult.Failure(null, "Expected RealDevice target")
        val encoded = URLEncoder.encode(name, Charsets.UTF_8.name())
        val req = Request.Builder()
            .url("http://${device.host}:${device.port}/api/files?name=$encoded")
            .applyAuth(device.secretHex)
            .post(pltBytes.toRequestBody(OCTET_STREAM))
            .build()
        return executeUnit(req)
    }

    override suspend fun deleteFile(target: PlotterTarget, name: String): HttpResult<Unit> {
        val device = target as? PlotterTarget.RealDevice
            ?: return HttpResult.Failure(null, "Expected RealDevice target")
        val encoded = URLEncoder.encode(name, Charsets.UTF_8.name())
        val req = Request.Builder()
            .url("http://${device.host}:${device.port}/api/files?name=$encoded")
            .applyAuth(device.secretHex)
            .delete()
            .build()
        return executeUnit(req)
    }

    override suspend fun runFile(target: PlotterTarget, name: String): HttpResult<Unit> {
        val device = target as? PlotterTarget.RealDevice
            ?: return HttpResult.Failure(null, "Expected RealDevice target")
        val encoded = URLEncoder.encode(name, Charsets.UTF_8.name())
        val req = Request.Builder()
            .url("http://${device.host}:${device.port}/api/files/run?name=$encoded")
            .applyAuth(device.secretHex)
            .post(ByteArray(0).toRequestBody(null))
            .build()
        return executeUnit(req)
    }

    private fun Request.Builder.applyAuth(secretHex: String?): Request.Builder = apply {
        if (!secretHex.isNullOrBlank()) {
            header(PlotterAuth.HTTP_AUTH_HEADER, secretHex.trim())
        }
    }

    private fun resolveClient(): OkHttpClient {
        val sf = wifiProvider?.wifiSocketFactory() ?: return baseClient
        return baseClient.newBuilder().socketFactory(sf).build()
    }

    private suspend fun <T> executeJson(request: Request, parser: (String) -> T): HttpResult<T> =
        when (val raw = executeRaw(request)) {
            is RawHttp.NetworkError -> HttpResult.Failure(null, raw.message)
            is RawHttp.ResponseData -> {
                if (raw.code in 200..299) {
                    try {
                        HttpResult.Success(parser(raw.body))
                    } catch (e: Exception) {
                        HttpResult.Failure(raw.code, e.message ?: "JSON decode error")
                    }
                } else {
                    HttpResult.Failure(raw.code, parseErrorBody(raw.body))
                }
            }
        }

    private suspend fun executeUnit(request: Request): HttpResult<Unit> =
        when (val raw = executeRaw(request)) {
            is RawHttp.NetworkError -> HttpResult.Failure(null, raw.message)
            is RawHttp.ResponseData -> {
                if (raw.code in 200..299) {
                    HttpResult.Success(Unit)
                } else {
                    HttpResult.Failure(raw.code, parseErrorBody(raw.body))
                }
            }
        }

    private sealed interface RawHttp {
        data class ResponseData(val code: Int, val body: String) : RawHttp
        data class NetworkError(val message: String) : RawHttp
    }

    private suspend fun executeRaw(request: Request): RawHttp = withContext(ioDispatcher) {
        val call = resolveClient().newCall(request)
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) {
                            cont.resume(RawHttp.NetworkError(e.message ?: "Network error"))
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use { res ->
                            val text = try {
                                res.body.string()
                            } catch (e: IOException) {
                                if (cont.isActive) {
                                    cont.resume(RawHttp.NetworkError(e.message ?: "Read error"))
                                }
                                return
                            }
                            if (cont.isActive) {
                                cont.resume(RawHttp.ResponseData(res.code, text))
                            }
                        }
                    }
                }
            )
        }
    }

    private fun parseErrorBody(body: String): String = try {
        PlotterJson.instance.decodeFromString(ApiErrorDto.serializer(), body).error
    } catch (_: Exception) {
        body.ifBlank { "HTTP error" }
    }

    companion object {
        private val OCTET_STREAM = "application/octet-stream".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}