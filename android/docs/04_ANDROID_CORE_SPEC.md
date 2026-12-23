> **Canonical Contract Notice (v2):** Implement the v2 binary framing (`PROTOCOL_VERSION = 2`), TOFU + offline HMAC-SHA256 auth, `boot_id` recovery, and Wi-Fi socket binding strictly against [`api/PROTOCOL_SPEC.md`](../../api/PROTOCOL_SPEC.md) (supersedes the 16-byte draft snippet below).

# 04_ANDROID_CORE_SPEC.md
# Android Application Architecture, Streaming Engine & UI Specification
# Target Audience: AI Mobile Engineers (Android / Kotlin / Jetpack Compose / MVI)
# Scope: App Lifecycle, Coroutines Pipeline, WebSocket Client & Flow Control

---

## 1. ARCHITECTURAL TOPOLOGY (CLEAN ARCHITECTURE + MVI)

The application follows strict Unidirectional Data Flow (UDF) using Model-View-Intent (MVI):

```
┌────────────────────────────────────────────────────────────────────────┐
│                        PRESENTATION (COMPOSE UI)                       │
│  • JoggerScreen (Manual D-Pad)       • StyleStudioScreen (Generative)  │
│  • DigitalTwinCanvas (Real-Time HUD) • CalibrationWizardScreen         │
└───────────────────────────────────┬────────────────────────────────────┘
                     User Intents   │   StateFlow<PlotterUiState>
                                    ▼
┌────────────────────────────────────────────────────────────────────────┐
│                        VIEWMODEL (STATE MACHINE)                       │
│  • Coordinates UI states, handles Coroutine dispatchers                │
│  • Dispatches mathematical vectorization to Dispatchers.Default        │
│  • Manages streaming execution loop on Dispatchers.IO                  │
└───────────────────────────────────┬────────────────────────────────────┘
                                    │ Executes Use Cases
                                    ▼
┌────────────────────────────────────────────────────────────────────────┐
│                          DOMAIN LAYER (USE CASES)                      │
│  • ProcessImageUseCase (CV Engines)  • OptimizePathUseCase (TSP/Sort)  │
│  • StreamVectorUseCase (Flow Control)• DiscoverDeviceUseCase (mDNS)    │
└───────────────────────────────────┬────────────────────────────────────┘
                                    │ Calls Repositories
                                    ▼
┌────────────────────────────────────────────────────────────────────────┐
│                           DATA LAYER (NETWORK & IO)                    │
│  • NsdDiscoveryManager (Android NsdManager for "_plotter._tcp")        │
│  • PlotterWebSocketClient (OkHttp WebSocket / Binary Framing)         │
│  • CalibrationPreferences (DataStore for Steps-Per-MM & Travel Limits) │
└────────────────────────────────────────────────────────────────────────┘
```

---

## 2. STATE MACHINE & DATA MODELS

### Master UI State:

```kotlin
data class PlotterUiState(
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val toolheadPosition: ToolheadPosition = ToolheadPosition(0f, 0f, 0f),
    val freeBufferSlots: Int = 32,
    val activeState: SystemState = SystemState.STATE_IDLE,
    val activeError: ErrorCode = ErrorCode.ERR_NONE,
    val printProgress: Float = 0.0f,       // 0.0 to 1.0
    val estimatedTimeRemainingSeconds: Long = 0,
    val totalMetersDrawn: Float = 0.0f
)

sealed interface ConnectionState {
    object Disconnected : ConnectionState
    object Discovering : ConnectionState
    data class Connected(val ipAddress: String, val latencyMs: Long) : ConnectionState
    data class Error(val message: String) : ConnectionState
}

data class ToolheadPosition(val xMm: Float, val yMm: Float, val zMm: Float)
```

---

## 3. ZERO-CONF NETWORK DISCOVERY (mDNS)

The application automatically resolves `_plotter._tcp` on local Wi-Fi:

```kotlin
class NsdDiscoveryManager(private val context: Context) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val SERVICE_TYPE = "_plotter._tcp."

    fun startDiscovery(onDeviceFound: (host: String, port: Int) -> Unit) {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType == SERVICE_TYPE) {
                    nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                        override fun onServiceResolved(resolvedInfo: NsdServiceInfo) {
                            val host = resolvedInfo.host.hostAddress ?: return
                            val port = resolvedInfo.port
                            onDeviceFound(host, port)
                        }
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                    })
                }
            }
            override fun onDiscoveryStarted(regType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    }
}
```

---

## 4. SLIDING-WINDOW STREAMING ENGINE (CREDIT-BASED FLOW CONTROL)

To prevent overflowing the ESP32’s 32-slot ring buffer, the streaming loop operates on a credit-based backpressure mechanism:

```kotlin
class MotionStreamingEngine(
    private val webSocketClient: PlotterWebSocketClient,
    private val telemetryFlow: StateFlow<TelemetryPacket>
) {
    private var sequenceCounter: Long = 0
    private var isPaused = false

    suspend fun streamPath(vectorPath: List<VectorPoint>) = withContext(Dispatchers.IO) {
        var currentIndex = 0
        val totalPoints = vectorPath.size

        while (currentIndex < totalPoints) {
            // Check for pause / cancellation
            if (isPaused) {
                delay(100)
                continue
            }

            // Read available slots from latest telemetry packet
            val availableCredits = telemetryFlow.value.freeBufferSlots

            if (availableCredits > 4) {
                // Determine batch size (fill up to half capacity, e.g., 8-16 packets)
                val batchSize = minOf(availableCredits - 2, totalPoints - currentIndex, 8)
                
                for (i in 0 until batchSize) {
                    val point = vectorPath[currentIndex]
                    val binaryPacket = serializeMotionPacket(
                        seqId = sequenceCounter++,
                        type = point.commandType,
                        targetXMm = point.x,
                        targetYMm = point.y,
                        targetZMm = point.z,
                        feedrateUs = point.feedrateUs
                    )
                    webSocketClient.sendBinary(binaryPacket)
                    currentIndex++
                }
            } else {
                // Wait for ESP32 to step motors and free slots (Core 0 ACK)
                delay(10)
            }
        }
    }

    private fun serializeMotionPacket(
        seqId: Long,
        type: CommandType,
        targetXMm: Float,
        targetYMm: Float,
        targetZMm: Float,
        feedrateUs: Int
    ): ByteArray {
        val buffer = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putShort(0xAA55.toShort())                       // Magic Header
        buffer.put(type.ordinal.toByte())                       // Command Type
        buffer.put(0.toByte())                                  // Flags
        buffer.putInt(seqId.toInt())                            // Monotonic Sequence ID
        buffer.putShort((targetXMm * 100f).toInt().toShort())   // Target X in 0.01 mm
        buffer.putShort((targetYMm * 100f).toInt().toShort())   // Target Y in 0.01 mm
        buffer.putShort((targetZMm * 100f).toInt().toShort())   // Target Z in 0.01 mm
        buffer.put((feedrateUs / 10).coerceIn(1, 255).toByte()) // Feedrate divisor
        buffer.put(computeCrc8(buffer.array(), 0, 15))          // CRC-8 Checksum
        return buffer.array()
    }
}
```

---

## 5. COORDINATE NORMALIZER & SCREEN TRANSFORMATIONS

All generative art generators output raw coordinates in normalized space $[0.0, 1.0]$. The normalizer scales them to the physical printable bed:

```kotlin
object CoordinateTransformer {
    fun normalizeToBed(
        normalizedX: Float, // 0.0 to 1.0
        normalizedY: Float, // 0.0 to 1.0
        maxXLimitMm: Float, // e.g., 100.0 mm
        maxYLimitMm: Float  // e.g., 100.0 mm
    ): Pair<Float, Float> {
        // Clamping to physical boundaries with 2mm safety margin
        val bedX = (normalizedX * (maxXLimitMm - 4.0f) + 2.0f).coerceIn(0f, maxXLimitMm)
        // Invert Y because screen space is top-down; CNC space is bottom-up
        val bedY = ((1.0f - normalizedY) * (maxYLimitMm - 4.0f) + 2.0f).coerceIn(0f, maxYLimitMm)
        return Pair(bedX, bedY)
    }
}
```

---

## 6. JETPACK COMPOSE REAL-TIME "DIGITAL TWIN" CANVAS

A dedicated hardware-accelerated Compose Canvas renders the physical toolhead in sync with real-time telemetry:

```kotlin
@Composable
fun DigitalTwinCanvas(
    toolheadPos: ToolheadPosition,
    plannedPath: List<Offset>,
    maxX: Float = 100f,
    maxY: Float = 100f,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.aspectRatio(1f)) {
        val scaleX = size.width / maxX
        val scaleY = size.height / maxY

        // Draw planned vector path (Light Gray)
        for (i in 0 until plannedPath.size - 1) {
            drawLine(
                color = Color.LightGray,
                start = Offset(plannedPath[i].x * scaleX, size.height - plannedPath[i].y * scaleY),
                end = Offset(plannedPath[i+1].x * scaleX, size.height - plannedPath[i+1].y * scaleY),
                strokeWidth = 1.5f
            )
        }

        // Draw current toolhead position (Live Pen Indicator)
        val penScreenPos = Offset(
            toolheadPos.xMm * scaleX,
            size.height - toolheadPos.yMm * scaleY
        )

        // Pen contact indicator (Blue if Z <= 0, Orange if lifted)
        val penColor = if (toolheadPos.zMm <= 0.0f) Color.Blue else Color(0xFFFF9800)
        drawCircle(color = penColor, radius = 6.dp.toPx(), center = penScreenPos)
        drawCircle(color = Color.White, radius = 2.dp.toPx(), center = penScreenPos)
    }
}
```
