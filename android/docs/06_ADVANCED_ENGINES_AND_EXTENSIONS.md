> **Canonical Contract Notice (v1.1):** Phase 4/5 extension ideas only. For QR pairing (`PLT1|...`), offline HMAC challenge-response, binary framing, and `.plt` files, strictly follow [`api/PROTOCOL_SPEC.md`](../../api/PROTOCOL_SPEC.md) (supersedes the draft QR/timestamp/16-byte snippets below).

# 06_ADVANCED_ENGINES_AND_EXTENSIONS.md
# Master Specification: Advanced Generative Engines, Physical UX, Security & Recovery
# Target Audience: AI Coding Agents (Cursor / Windsurf / LLM Engineers)
# Scope: Extension Modules for Android (Kotlin/NDK) & ESP32-S3 Firmware (C++/PlatformIO)

---

## 1. ADVANCED GENERATIVE ART ENGINES (PHASE 4 EXPANSIONS)

These engines expand the vector styling pipeline defined in `05_MATH_ALGORITHMS.md`. All algorithms ingest a normalized bitmap or source text and emit discrete `VectorPath` lists normalized to bed coordinates.

```
┌────────────────────────────────────────────────────────────────────────┐
│                      ADVANCED GENERATIVE PIPELINE                      │
├───────────────────────────────┬────────────────────────────────────────┤
│ Stylistic / Tonal Vectorizers │ Geometric & Transformative Engines     │
├───────────────────────────────┼────────────────────────────────────────┤
│ • Wall Street Journal Hedcut  │ • Virtual String Art (Radon Chords)    │
│ • Darkest-Trace-Erase Sketch  │ • Cylindrical Anamorphic Projection    │
│ • Streamline Flow Fields(LIC) │ • Micro-Text Vector Steganography      │
│ • On-Device Neural Line (ONNX)│ • Connected Text-to-Cursive Engine     │
└───────────────────────────────┴────────────────────────────────────────┘
```

---

### 1.1 Wall Street Journal "Hedcut" Engine
Combines directional hatching with Lloyd-relaxed Voronoi stipples to mimic vintage financial newspaper portraits.

```kotlin
class HedcutEngine(
    private val dotSpacingMm: Float = 1.2f,
    private val minHatchSpacingMm: Float = 0.6f,
    private val maxHatchSpacingMm: Float = 2.0f
) {
    fun process(bitmap: Bitmap): VectorPath {
        val width = bitmap.width
        val height = bitmap.height
        val luminance = Array(width) { x -> FloatArray(height) { y -> bitmap.getLuminance(x, y) } }
        val segments = mutableListOf<VectorSegment>()

        // 1. Tonal Segmentation:
        // Shadows: < 0.35 | Mid-tones: 0.35 .. 0.75 | Highlights: > 0.75 (Empty paper)

        // 2. Mid-tones -> Lloyd-Relaxed Stipples
        val stipplePoints = generateVoronoiStipples(luminance, targetRange = 0.35f..0.75f, dotSpacingMm)
        for (pt in stipplePoints) {
            // Draw a tiny circular stroke (radius 0.2mm) to drop a solid BIC ink dot
            segments.addAll(createMicroDot(pt, radiusMm = 0.2f))
        }

        // 3. Shadows -> Directional Contour Hatching
        val shadowLines = generateDirectionalHatching(luminance, threshold = 0.35f)
        segments.addAll(shadowLines)

        return segments
    }

    private fun generateDirectionalHatching(lum: Array<FloatArray>, threshold: Float): VectorPath {
        val lines = mutableListOf<VectorSegment>()
        val w = lum.size
        val h = lum[0].size

        var y = 0f
        while (y < h) {
            var x = 0f
            while (x < w) {
                val l = lum[x.toInt()][y.toInt()]
                if (l < threshold) {
                    // Compute gradient orientation theta = atan2(gy, gx) + 90 deg
                    val gx = lum[(x + 1).coerceAtMost(w - 1f).toInt()][y.toInt()] - lum[(x - 1).coerceAtLeast(0f).toInt()][y.toInt()]
                    val gy = lum[x.toInt()][(y + 1).coerceAtMost(h - 1f).toInt()] - lum[x.toInt()][(y - 1).coerceAtLeast(0f).toInt()]
                    val angle = atan2(gy.toDouble(), gx.toDouble()) + (Math.PI / 2.0)

                    val strokeLength = 3.0f // mm
                    val p1 = Point2D(x - (cos(angle) * strokeLength / 2).toFloat(), y - (sin(angle) * strokeLength / 2).toFloat())
                    val p2 = Point2D(x + (cos(angle) * strokeLength / 2).toFloat(), y + (sin(angle) * strokeLength / 2).toFloat())
                    lines.add(VectorSegment(p1, p2, isPenDown = true, zDepthMm = 0.0f))
                }
                x += minHatchSpacingMm
            }
            y += minHatchSpacingMm
        }
        return lines
    }

    private fun createMicroDot(center: Point2D, radiusMm: Float): VectorPath {
        val steps = 6
        val poly = mutableListOf<VectorSegment>()
        for (i in 0 until steps) {
            val a1 = (2 * Math.PI * i / steps).toFloat()
            val a2 = (2 * Math.PI * (i + 1) / steps).toFloat()
            poly.add(VectorSegment(
                Point2D(center.x + cos(a1) * radiusMm, center.y + sin(a1) * radiusMm),
                Point2D(center.x + cos(a2) * radiusMm, center.y + sin(a2) * radiusMm),
                isPenDown = true,
                zDepthMm = 0.0f
            ))
        }
        return poly
    }
}
```

---

### 1.2 "Darkest-Trace-Erase" Sketching Algorithm
Emulates a human artist sketching with a graphite pencil: repeatedly locates the darkest remaining optical path, draws a short stroke along its flow, and attenuates local image darkness until target contrast is satisfied.

```kotlin
fun darkestTraceErase(
    luminanceMatrix: Array<FloatArray>, // 0.0 = Black, 1.0 = White
    totalStrokes: Int = 1800,
    strokeLengthMm: Float = 6.0f,
    attenuationFactor: Float = 0.35f
): VectorPath {
    val w = luminanceMatrix.size
    val h = luminanceMatrix[0].size
    val segments = mutableListOf<VectorSegment>()

    for (step in 0 until totalStrokes) {
        // Step 1: Locate darkest pixel coordinate
        var minLum = 1.0f
        var targetX = 0
        var targetY = 0

        for (x in 0 until w) {
            for (y in 0 until h) {
                if (luminanceMatrix[x][y] < minLum) {
                    minLum = luminanceMatrix[x][y]
                    targetX = x
                    targetY = y
                }
            }
        }

        if (minLum > 0.85f) break // Terminate early when drawing is fully resolved

        // Step 2: Compute tangent flow along minimum darkness variation
        val angle = computeTangentAngle(luminanceMatrix, targetX, targetY)
        val p1 = Point2D(
            (targetX - cos(angle) * (strokeLengthMm / 2)).toFloat(),
            (targetY - sin(angle) * (strokeLengthMm / 2)).toFloat()
        )
        val p2 = Point2D(
            (targetX + cos(angle) * (strokeLengthMm / 2)).toFloat(),
            (targetY + sin(angle) * (strokeLengthMm / 2)).toFloat()
        )

        segments.add(VectorSegment(p1, p2, isPenDown = true, zDepthMm = 0.0f))

        // Step 3: "Erase" (lighten) along the vector segment to prevent repeated selection
        attenuateLine(luminanceMatrix, p1, p2, attenuationFactor)
    }
    return segments
}
```

---

### 1.3 Virtual String Art / Radon Chord Engine
Transforms a circular frame into hundreds of straight chord lines passing between discrete virtual perimeter pins without lifting the pen.

```
Perimeter Pin Circle (N=256) ──► Greedy Radon Step ──► Evaluate Darkest Chord ──► Continuous Chords
```

```kotlin
class StringArtEngine(
    private val pinCount: Int = 256,
    private val radiusMm: Float = 45.0f,
    private val maxChords: Int = 1500,
    private val lineWeightAttenuation: Float = 0.18f
) {
    fun process(luminance: Array<FloatArray>): VectorPath {
        val pins = Array(pinCount) { i ->
            val angle = 2.0 * Math.PI * i / pinCount
            Point2D(
                x = (radiusMm + radiusMm * cos(angle)).toFloat(),
                y = (radiusMm + radiusMm * sin(angle)).toFloat()
            )
        }

        val segments = mutableListOf<VectorSegment>()
        var currentPin = 0

        for (chord in 0 until maxChords) {
            var bestPin = -1
            var maxDarkness = -1.0f

            for (testPin in 0 until pinCount) {
                // Avoid drawing to adjacent neighbor pins
                val pinDist = abs(testPin - currentPin)
                if (pinDist < 15 || (pinCount - pinDist) < 15) continue

                val score = calculateLineDarkness(luminance, pins[currentPin], pins[testPin])
                if (score > maxDarkness) {
                    maxDarkness = score
                    bestPin = testPin
                }
            }

            if (bestPin == -1 || maxDarkness <= 0.05f) break

            segments.add(VectorSegment(pins[currentPin], pins[bestPin], isPenDown = true, zDepthMm = 0.0f))
            attenuateLine(luminance, pins[currentPin], pins[bestPin], lineWeightAttenuation)
            currentPin = bestPin
        }
        return segments
    }
}
```

---

### 1.4 Streamline Flow Fields via Line Integral Convolution (LIC)
Extracts coherent, fluid, swirling vector curves (similar to Van Gogh’s *The Starry Night*) along luminance gradients.

```kotlin
fun generateFlowFields(
    luminance: Array<FloatArray>,
    numStreamlines: Int = 300,
    maxSteps: Int = 60,
    stepSizeMm: Float = 0.8f
): VectorPath {
    val w = luminance.size
    val h = luminance[0].size
    val paths = mutableListOf<VectorSegment>()

    // Run 4th-order Runge-Kutta (RK4) integration from seed points
    for (i in 0 until numStreamlines) {
        var currentX = Random.nextFloat() * (w - 1)
        var currentY = Random.nextFloat() * (h - 1)

        for (step in 0 until maxSteps) {
            val ix = currentX.toInt().coerceIn(0, w - 2)
            val iy = currentY.toInt().coerceIn(0, h - 2)

            // Vector direction orthogonal to image gradient
            val gx = luminance[ix + 1][iy] - luminance[ix][iy]
            val gy = luminance[ix][iy + 1] - luminance[ix][iy]
            val mag = sqrt(gx * gx + gy * gy)

            if (mag < 0.01f) break // Dead zone (flat tone)

            val vx = -gy / mag
            val vy = gx / mag

            val nextX = currentX + vx * stepSizeMm
            val nextY = currentY + vy * stepSizeMm

            if (nextX !in 0f..(w - 1f) || nextY !in 0f..(h - 1f)) break

            paths.add(VectorSegment(
                Point2D(currentX, currentY),
                Point2D(nextX, nextY),
                isPenDown = true,
                zDepthMm = 0.0f
            ))

            currentX = nextX
            currentY = nextY
        }
    }
    return paths
}
```

---

### 1.5 Cylindrical Anamorphic Transformation
Mathematically warps 2D coordinates outward into a distorted circular disc. The image appears photorealistic only when viewed in the reflection of a cylindrical mirror placed at $(X_{\text{center}}, Y_{\text{center}})$.

```kotlin
object AnamorphicTransformer {
    fun transformPath(
        path: VectorPath,
        mirrorRadiusMm: Float = 15.0f,
        viewHeightMm: Float = 85.0f,
        center: Point2D = Point2D(50.0f, 50.0f)
    ): VectorPath {
        return path.map { segment ->
            VectorSegment(
                start = transformPoint(segment.start, mirrorRadiusMm, viewHeightMm, center),
                end = transformPoint(segment.end, mirrorRadiusMm, viewHeightMm, center),
                isPenDown = segment.isPenDown,
                zDepthMm = segment.zDepthMm
            )
        }
    }

    private fun transformPoint(
        p: Point2D,
        rMirror: Float,
        hView: Float,
        center: Point2D
    ): Point2D {
        val relX = p.x - center.x
        val relY = p.y - center.y
        val r = sqrt(relX * relX + relY * relY)
        val theta = atan2(relY.toDouble(), relX.toDouble())

        // Non-linear anamorphic projection formula
        val rAnamorphic = (rMirror * hView) / (hView - r).coerceAtLeast(1.0f)

        return Point2D(
            x = (center.x + rAnamorphic * cos(theta)).toFloat(),
            y = (center.y + rAnamorphic * sin(theta)).toFloat()
        )
    }
}
```

---

### 1.6 Micro-Text Vector Steganography Engine
Replaces traditional continuous hatch lines with microscopic, readable vector text (letters, poems, cryptographic tokens) tracing along shade vectors.

```kotlin
class MicroTextSteganographer(
    private val textPayload: String = "PROJECT-IOT-PLOTTER-ESP32-S3-SECURE-TOKEN-",
    private val charHeightMm: Float = 1.2f // Physical legibility threshold for 0.4mm BIC nib
) {
    fun convertHatchToText(hatchLines: VectorPath): VectorPath {
        val textVectors = mutableListOf<VectorSegment>()
        var charIndex = 0

        for (line in hatchLines) {
            val length = distance(line.start, line.end)
            val charWidth = charHeightMm * 0.7f
            val charCapacity = (length / charWidth).toInt()
            val angle = atan2(line.end.y - line.start.y, line.end.x - line.start.x)

            for (i in 0 until charCapacity) {
                val char = textPayload[charIndex % textPayload.length]
                charIndex++

                val baselinePos = Point2D(
                    x = line.start.x + cos(angle) * (i * charWidth),
                    y = line.start.y + sin(angle) * (i * charWidth)
                )

                // Render character strokes via Hershey Vector Font primitives
                val glyphStrokes = HersheyFont.renderChar(char, baselinePos, charHeightMm, angle)
                textVectors.addAll(glyphStrokes)
            }
        }
        return textVectors
    }
}
```

---

### 1.7 Text-to-Cursive Handwriting Engine
Transforms ASCII strings into continuous cursive Bezier ligatures with natural human baseline and slant jitters.

```kotlin
object CursiveSynthesisEngine {
    fun synthesizeText(text: String, startPos: Point2D, lineLengthMm: Float): VectorPath {
        val segments = mutableListOf<VectorSegment>()
        var cursor = startPos
        val charWidthMm = 2.4f

        text.forEachIndexed { index, char ->
            // Introduce human variance using 1D noise
            val baselineJitter = ((Math.sin(index * 1.8) * 0.25)).toFloat() // ±0.25mm
            val slantVariance = ((Math.cos(index * 1.2) * 0.10)).toFloat()

            val charStart = Point2D(cursor.x, cursor.y + baselineJitter)
            val glyphPath = CursiveGlyphTable.getConnectedSpline(char, charStart, charWidthMm, slantVariance)

            segments.addAll(glyphPath)
            cursor = Point2D(cursor.x + charWidthMm, cursor.y)
        }
        return segments
    }
}
```

---

### 1.8 On-Device Neural Line Extraction (ONNX Runtime Mobile)
Runs quantized INT8 neural line extractors (e.g., *Informative Drawings*) locally on the Android device via NNAPI to extract contour sketches in under 1 second without internet access.

```kotlin
class OnnxLineExtractor(private val context: Context) {
    private val ortEnv = OrtEnvironment.getEnvironment()
    private val ortSession: OrtSession

    init {
        val modelBytes = context.assets.open("informative_drawings_int8.onnx").readBytes()
        ortSession = ortEnv.createSession(modelBytes, OrtSession.SessionOptions().apply {
            addConfigEntry("session.load_model_format", "ONNX")
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        })
    }

    fun extractLineMap(inputBitmap: Bitmap): Bitmap {
        val resized = Bitmap.createScaledBitmap(inputBitmap, 512, 512, true)
        val inputTensor = bitmapToFloatBufferTensor(resized)

        val results = ortSession.run(mapOf("input" to inputTensor))
        val outputTensor = results[0].value as Array<Array<FloatArray>>

        return tensorToGrayscaleBitmap(outputTensor, 512, 512)
    }
}
```

---

## 2. COMPUTATIONAL GEOMETRY: BI-ARC CURVE COMPRESSION

Compresses chains of $N$ discrete linear segments into smooth circular arcs, reducing packet bandwidth and ESP32 RAM utilization by up to $80\%$.

```kotlin
object BiArcCompressor {
    data class ArcSegment(
        val center: Point2D,
        val radius: Float,
        val startAngle: Float,
        val endAngle: Float,
        val isClockwise: Boolean
    )

    fun fitBiArc(points: List<Point2D>, toleranceMm: Float = 0.05f): List<Any> {
        if (points.size < 3) return points
        val outputCommands = mutableListOf<Any>()
        var startIndex = 0

        while (startIndex < points.size - 2) {
            var endIndex = (startIndex + 2).coerceAtMost(points.size - 1)
            var bestCenter = Point2D(0f, 0f)
            var bestRadius = 0f
            var validArc = false

            while (endIndex < points.size) {
                val p1 = points[startIndex]
                val p2 = points[(startIndex + endIndex) / 2]
                val p3 = points[endIndex]

                val circle = computeCircumcircle(p1, p2, p3)
                if (circle == null) break

                // Validate that all intermediate points lie within tolerance of the arc
                val maxDev = points.subList(startIndex, endIndex).maxOf { pt ->
                    abs(distance(pt, circle.first) - circle.second)
                }

                if (maxDev <= toleranceMm) {
                    bestCenter = circle.first
                    bestRadius = circle.second
                    validArc = true
                    endIndex++
                } else {
                    break
                }
            }

            if (validArc && (endIndex - startIndex) > 4) {
                outputCommands.add(ArcSegment(bestCenter, bestRadius, 0f, 0f, true))
                startIndex = endIndex - 1
            } else {
                outputCommands.add(points[startIndex])
                startIndex++
            }
        }
        return outputCommands
    }

    private fun computeCircumcircle(p1: Point2D, p2: Point2D, p3: Point2D): Pair<Point2D, Float>? {
        val d = 2 * (p1.x * (p2.y - p3.y) + p2.x * (p3.y - p1.y) + p3.x * (p1.y - p2.y))
        if (abs(d) < 1e-6) return null

        val ux = ((p1.x * p1.x + p1.y * p1.y) * (p2.y - p3.y) +
                  (p2.x * p2.x + p2.y * p2.y) * (p3.y - p1.y) +
                  (p3.x * p3.x + p3.y * p3.y) * (p1.y - p2.y)) / d
        val uy = ((p1.x * p1.x + p1.y * p1.y) * (p3.x - p2.x) +
                  (p2.x * p2.x + p2.y * p2.y) * (p1.x - p3.x) +
                  (p3.x * p3.x + p3.y * p3.y) * (p2.x - p1.x)) / d

        val center = Point2D(ux, uy)
        val radius = distance(center, p1)
        return Pair(center, radius)
    }
}
```

---

## 3. ANDROID FAULT RECOVERY, ZERO-TRUST SECURITY & AR ALIGNMENT

```
               ZERO-TRUST INITIALIZATION & FAULT TOLERANCE
 ┌─────────────────┐       Dynamic QR Scan       ┌──────────────────┐
 │ ESP32-S3 Device │ ──────────────────────────► │ Android Terminal │
 │ Displays PubKey │ ◄────────────────────────── │ Handshake Proof  │
 └────────┬────────┘   HMAC-SHA256 Auth Frame    └────────┬─────────┘
          │                                               │
          │             [ Mid-Print Wi-Fi Drop ]          │
          ▼                                               ▼
 [ Pauses Carriage ]   GET_LAST_ACK_SEQ (Sync)   [ Rewinds Stream ]
 [ Preserves Coords] ◄────────────────────────── [ Resumes Mid-Path]
```

---

### 3.1 Lossless Wi-Fi Disconnect & Recovery Engine
Guarantees zero ruined paper if Wi-Fi connection drops or user moves out of range.

```kotlin
class LosslessRecoveryEngine(
    private val client: PlotterWebSocketClient,
    private val streamingEngine: MotionStreamingEngine
) {
    suspend fun recoverSession(
        fullJobVectors: List<VectorSegment>,
        onProgress: (Int, Int) -> Unit
    ) = withContext(Dispatchers.IO) {
        // Step 1: Re-establish transport connection
        client.reconnect()

        // Step 2: Query ESP32 for the last acknowledged sequence ID
        val status = client.requestTelemetry()
        val lastExecutedSeq = status.lastAckSeq

        // Step 3: Rewind the vector iterator to (lastExecutedSeq + 1)
        val resumeIndex = fullJobVectors.indexOfFirst { it.seqId == lastExecutedSeq + 1 }

        if (resumeIndex != -1) {
            val remainingVectors = fullJobVectors.subList(resumeIndex, fullJobVectors.size)
            
            // Step 4: Issue resume latch to motion core
            client.sendSystemCommand(CommandType.CMD_RESUME)
            
            // Step 5: Resume sliding-window streaming
            streamingEngine.streamPath(remainingVectors)
        }
    }
}
```

---

### 3.2 Ephemeral Dynamic QR Pairing & HMAC-SHA256 Security Stack
Prevents unauthorized control of the plotter on open or shared Wi-Fi networks.

```
On-Screen QR Data Format:
PLOTTER_AUTH|IP:192.168.1.105|PORT:8080|EXP:1710000000|SECRET:A8F4B92C...
```

```kotlin
class SecurityTokenManager(private val context: Context) {
    // Generate and store master keys inside Android Hardware Keystore (StrongBox/TEE)
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun generateSignedHandshake(secretHex: String, timestamp: Long): ByteArray {
        val secretBytes = secretHex.decodeHex()
        val hmac = Mac.getInstance("HmacSHA256")
        val keySpec = SecretKeySpec(secretBytes, "HmacSHA256")
        hmac.init(keySpec)

        val payload = ByteBuffer.allocate(12)
            .putLong(timestamp)
            .putInt(Random.nextInt())
            .array()

        val signature = hmac.doFinal(payload)

        // Envelope: [Payload (12 Bytes)] + [HMAC Signature (32 Bytes)]
        return payload + signature
    }
}
```

---

### 3.3 CameraX / OpenCV Paper Corner Detection & AR Alignment
Detects physical sheet edges and projects a scaled augmented reality overlay of the vector drawing onto the real paper surface before initiating printing.

```kotlin
class PaperDetectionAnalyzer(
    private val onPaperDetected: (homographyMatrix: Mat, corners: List<Point2D>) -> Unit
) : ImageAnalysis.Analyzer {

    override fun analyze(imageProxy: ImageProxy) {
        val mat = imageProxyToMat(imageProxy)
        val gray = Mat()
        val blurred = Mat()
        val edges = Mat()

        Imgproc.cvtColor(mat, gray, Imgproc.COLOR_RGBA2GRAY)
        Imgproc.GaussianBlur(gray, blurred, Size(5.0, 5.0), 0.0)
        Imgproc.Canny(blurred, edges, 50.0, 150.0)

        val contours = mutableListOf<MatOfPoint>()
        val hierarchy = Mat()
        Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

        // Find largest 4-point convex polygon
        var maxArea = 1000.0
        var bestQuad: MatOfPoint2f? = null

        for (contour in contours) {
            val c2f = MatOfPoint2f(*contour.toArray())
            val peri = Imgproc.arcLength(c2f, true)
            val approx = MatOfPoint2f()
            Imgproc.approxPolyDP(c2f, approx, 0.02 * peri, true)

            if (approx.total() == 4L && Imgproc.isContourConvex(MatOfPoint(*approx.toArray()))) {
                val area = Imgproc.contourArea(approx)
                if (area > maxArea) {
                    maxArea = area
                    bestQuad = approx
                }
            }
        }

        bestQuad?.let { quad ->
            val detectedCorners = quad.toArray().map { Point2D(it.x.toFloat(), it.y.toFloat()) }
            val homography = Imgproc.getPerspectiveTransform(
                quad,
                createStandardBedMat(bedWidthMm = 100f, bedHeightMm = 100f)
            )
            onPaperDetected(homography, detectedCorners)
        }
        imageProxy.close()
    }
}
```

---

## 4. ESP32-S3 FIRMWARE EXTENSIONS (CHIPTUNES, TFT UI & FLASH)

```
┌────────────────────────────────────────────────────────────────────────┐
│                        ESP32-S3 ADVANCED FIRMWARE                      │
├───────────────────────────────┬────────────────────────────────────────┤
│ Audio & Physical Effects      │ UI & Local Storage                     │
├───────────────────────────────┼────────────────────────────────────────┤
│ • Stepper Coil Chiptune Engine│ • 1.8" ST7735 Full HUD Layout & Render │
│ • Non-moving frequency buzzer │ • Dynamic QR Code Generator on TFT     │
│ • Completion Jingle & Chords  │ • LittleFS Standalone Vector Gallery   │
└───────────────────────────────┴────────────────────────────────────────┘
```

---

### 4.1 Stepper Chiptune Audio Engine (Buzzerless Music)
Vibrates the 28BYJ-48 internal motor rotor coils at specific audible frequencies without causing net linear movement of the axis carriage.

```c
#include <Arduino.h>

typedef struct {
    uint16_t freq_hz;     // Musical frequency (Hz)
    uint16_t duration_ms; // Duration (ms)
} ChiptuneNote_t;

// Victory completion melody (Super Mario Level Complete riff)
static const ChiptuneNote_t VICTORY_JINGLE[] = {
    { 262, 120 }, { 330, 120 }, { 392, 120 }, { 523, 250 },
    { 392, 120 }, { 523, 400 }
};

void play_stepper_tone(uint8_t axis, uint16_t freq_hz, uint16_t duration_ms) {
    if (freq_hz == 0) {
        vTaskDelay(pdMS_TO_TICKS(duration_ms));
        return;
    }

    uint32_t period_us = 1000000 / freq_hz;
    uint32_t half_period_us = period_us / 2;
    uint32_t total_cycles = ((uint32_t)freq_hz * duration_ms) / 1000;

    for (uint32_t i = 0; i < total_cycles; i++) {
        // Alternate phase coils to vibrate rotor while net step displacement remains zero
        write_motor_pins(axis, 0b0011); // Phase AB
        esp_rom_delay_us(half_period_us);
        write_motor_pins(axis, 0b1100); // Phase CD
        esp_rom_delay_us(half_period_us);
    }
}

void play_completion_jingle() {
    for (size_t i = 0; i < sizeof(VICTORY_JINGLE) / sizeof(ChiptuneNote_t); i++) {
        play_stepper_tone(AXIS_X, VICTORY_JINGLE[i].freq_hz, VICTORY_JINGLE[i].duration_ms);
        vTaskDelay(pdMS_TO_TICKS(20)); // Inter-note articulation gap
    }
    deenergize_all_motors();
}
```

---

### 4.2 1.8" ST7735 TFT Screen Dashboard Layout & QR Render Engine
Renders a 16-bit RGB565 HUD displaying real-time coordinate positions, buffer health, network status, and pairing QR codes.

```c
#include <Adafruit_GFX.h>
#include <Adafruit_ST7735.h>
#include <qrcode.h>

extern Adafruit_ST7735 tft;

void tft_render_hud(
    float current_x,
    float current_y,
    float current_z,
    uint8_t free_slots,
    const char* ip_str,
    uint8_t state
) {
    // 1. Header Bar (Rows 0 to 20)
    tft.fillRect(0, 0, 128, 20, ST77XX_BLACK);
    tft.setCursor(2, 4);
    tft.setTextColor(ST77XX_GREEN);
    tft.setTextSize(1);
    tft.printf("IP: %s", ip_str);

    // 2. Coordinate HUD Box (Rows 22 to 75)
    tft.drawRect(0, 22, 128, 55, ST77XX_WHITE);
    tft.setCursor(5, 27);
    tft.setTextColor(ST77XX_CYAN);
    tft.printf("X: %06.2f mm", current_x);
    tft.setCursor(5, 42);
    tft.printf("Y: %06.2f mm", current_y);
    tft.setCursor(5, 57);
    tft.printf("Z: %+05.2f mm", current_z);

    // 3. Ring Buffer Gauge Bar (Rows 80 to 95)
    tft.setCursor(2, 82);
    tft.setTextColor(ST77XX_YELLOW);
    tft.print("BUF:");
    uint8_t bar_width = ((32 - free_slots) * 90) / 32;
    tft.drawRect(30, 81, 94, 10, ST77XX_WHITE);
    tft.fillRect(32, 83, bar_width, 6, ST77XX_ORANGE);

    // 4. State Badge (Rows 100 to 120)
    tft.setCursor(2, 102);
    if (state == 2) { // STREAMING
        tft.setTextColor(ST77XX_GREEN);
        tft.print("STATUS: PLOTTING");
    } else if (state == 6) { // ESTOP
        tft.setTextColor(ST77XX_RED);
        tft.print("STATUS: EMERGENCY STOP");
    } else {
        tft.setTextColor(ST77XX_BLUE);
        tft.print("STATUS: READY / IDLE");
    }
}

// Display dynamic cryptographic pairing QR code
void tft_render_pairing_qr(const char* payload) {
    QRCode qrcode;
    uint8_t qrcodeData[qrcode_getBufferSize(3)];
    qrcode_initText(&qrcode, qrcodeData, 3, 0, payload);

    tft.fillScreen(ST77XX_WHITE);
    int offset_x = (128 - qrcode.size * 3) / 2;
    int offset_y = (160 - qrcode.size * 3) / 2;

    for (uint8_t y = 0; y < qrcode.size; y++) {
        for (uint8_t x = 0; x < qrcode.size; x++) {
            if (qrcode_getModule(&qrcode, x, y)) {
                tft.fillRect(offset_x + x * 3, offset_y + y * 3, 3, 3, ST77XX_BLACK);
            }
        }
    }
}
```

---

### 4.3 LittleFS Standalone Flash Gallery Engine
Enables offline vector plotting directly from internal ESP32 Flash memory via keypad selection without requiring an active smartphone connection.

```c
#include <LittleFS.h>

void execute_offline_plot(const char* filepath) {
    File file = LittleFS.open(filepath, "r");
    if (!file) return;

    // Direct binary stream into motion ring buffer
    while (file.available() >= 16) {
        uint8_t raw_packet[16];
        file.read(raw_packet, 16);

        // Wait until Core 1 motion worker frees space in the ring buffer
        while (ring_buffer_is_full(&g_motion_ring_buffer)) {
            vTaskDelay(pdMS_TO_TICKS(5));
        }

        // Enqueue directly as local MotionBlock
        enqueue_binary_packet(raw_packet);
    }
    file.close();
}
```