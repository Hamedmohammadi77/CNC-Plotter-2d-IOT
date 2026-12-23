> **Canonical Contract Notice (v2):** Backlash compensation is owned by ESP32 firmware (`backlash_mode = 1`). Android streams pure geometric `0.01 mm` coordinates and MUST NOT double-compensate unless `backlash_mode == 0`.


# 05_MATH_ALGORITHMS.md
# Mathematical Specifications, Generative Art Engines & Kinematic Algorithms
# Target Audience: AI Computational Geometry / Vision Engineers (Kotlin / NDK / C++)
# Scope: Generative Art Pipelines, Path Optimization, Backlash Math & Ink Physics

---

## 1. DATA STRUCTURES & CORE TYPES

```kotlin
data class Point2D(val x: Float, val y: Float)

data class VectorSegment(
    val start: Point2D,
    val end: Point2D,
    val isPenDown: Boolean = true,
    val zDepthMm: Float = 0.0f // 0.0 = standard, negative = pressure
)

typealias VectorPath = List<VectorSegment>
```

---

## 2. GENERATIVE ART ENGINE 1: TSP SINGLE-LINE (ZERO PEN-LIFTS)

Converts a grayscale bitmap into a single, unbroken line covering the portrait.

```
Grayscale Bitmap ──► Floyd-Steinberg / Stipple Filter ──► Point Cloud (N points) ──► 2-Opt TSP Solver ──► Continuous Vector Loop
```

### Algorithm Pipeline:
1. **Weighted Stippling:** Sample $N$ points (typically $1,000 \le N \le 3,000$) where point density is proportional to local pixel darkness:
   $$P(\text{point at } x, y) = 1.0 - \frac{\text{Luminance}(x, y)}{255.0}$$
2. **Initial Path (Greedy Nearest Neighbor):**
   * Start at $p_0$. Connect to the nearest unvisited point $p_i$ until all $N$ points are chained into a closed loop.
3. **2-Opt Optimization Loop:**
   * Iteratively uncross intersecting segments to shorten overall path length:

```kotlin
fun optimize2Opt(points: MutableList<Point2D>, maxIterations: Int = 50): List<Point2D> {
    var improved = true
    var iteration = 0
    val n = points.size

    while (improved && iteration < maxIterations) {
        improved = false
        iteration++
        for (i in 0 until n - 1) {
            for (j in i + 2 until n) {
                val d1 = distance(points[i], points[i + 1]) + distance(points[j], points[(j + 1) % n])
                val d2 = distance(points[i], points[j]) + distance(points[i + 1], points[(j + 1) % n])

                if (d2 < d1) {
                    // Reverse subarray from i+1 to j
                    points.subList(i + 1, j + 1).reverse()
                    improved = true
                }
            }
        }
    }
    return points
}
```

---

## 3. GENERATIVE ART ENGINE 2: AM/FM SQUIGGLE SCANLINES

Draws continuous horizontal waveforms across the paper whose frequency (FM) and amplitude (AM) modulate with image darkness.

### Mathematical Formulation:
For each scanline $y_k \in [0, Y_{\max}]$ with vertical spacing $\Delta y$:
$$x(t) = t, \quad t \in [0, X_{\max}]$$
$$y(t) = y_k + A(x, y) \cdot \sin(\omega(x, y) \cdot t)$$

Where local darkness $D(x, y) \in [0.0, 1.0]$ ($1.0 = \text{black}$):
* **Amplitude Modulation:** $A(x, y) = A_{\min} + D(x, y) \cdot (A_{\max} - A_{\min})$
* **Frequency Modulation:** $\omega(x, y) = \omega_{\min} + D(x, y) \cdot (\omega_{\max} - \omega_{\min})$

* **Single-Stroke Boustrophedon Traversal:**
  * Even lines sweep $X: 0 \longrightarrow X_{\max}$.
  * Connect end of line $k$ to start of line $k+1$ along the border without lifting the pen.
  * Odd lines sweep $X: X_{\max} \longrightarrow 0$.

---

## 4. GENERATIVE ART ENGINE 3: FDoG (FLOW-BASED DIFFERENCE OF GAUSSIANS)

Traces smooth, comic-book style vector contours following natural shape gradients rather than pixel noise.

### Step 1: Construct Edge Tangent Flow (ETF)
For each pixel $p$, compute the local spatial gradient $(g_x, g_y)$ using Sobel kernels. The initial perpendicular tangent vector is:
$$\mathbf{t}_0(p) = (-g_y, g_x) / \|(-g_y, g_x)\|$$
Iteratively smooth the vector field over a local neighborhood $\Omega(p)$:
$$\mathbf{t}_{k+1}(p) = \frac{1}{Z} \sum_{q \in \Omega(p)} \omega_s(p, q) \cdot \mathbf{t}_k(q) \cdot \text{sign}(\mathbf{t}_k(p) \cdot \mathbf{t}_k(q))$$

### Step 2: Directional 1D Gaussian Convolution along ETF
Filter pixel luminance along the flow line $\mathbf{t}(p)$ with kernel standard deviation $\sigma_m$, followed by an orthogonal Difference-of-Gaussians ($\sigma_c, \sigma_s$):
$$\text{FDoG}(p) = G_{\sigma_c}(p) - \rho \cdot G_{\sigma_s}(p)$$
Where $\rho \approx 0.97$. Threshold results into binary vector contours.

---

## 5. GENERATIVE ART ENGINE 4: FAST MARCHING TOPOGRAPHIC CONTOURS (FMM)

Generates "fingerprint" elevation contours by solving the Eikonal equation across image luminance.

### Mathematical Formulation:
Treat normalized pixel brightness as propagation speed $F(x, y) \in (0, 1]$:
$$\|\nabla T(x, y)\| = \frac{1}{F(x, y)}$$
1. Place a virtual seed point at $(x_{\text{center}}, y_{\text{center}})$. Set $T(\text{seed}) = 0$.
2. Run the **Fast Marching Method** using a min-heap priority queue to solve travel-time field $T(x, y)$ outward across the entire image grid.
3. Extract isolines where $T(x, y) = k \cdot \Delta T$ for $k \in \{1, 2, \dots, K\}$ using Marching Squares.
4. Output: Set of concentric, smooth closed-contour elevation loops.

---

## 6. KINEMATICS, INK PHYSICS & PATH OPTIMIZATION ALGORITHMS

### A. Software Backlash Hysteresis Compensation
Corrects for mechanical gear slop in the 28BYJ-48 internal gearbox.

```kotlin
class BacklashCompensator(
    private val backlashStepsX: Int = 22,
    private val backlashStepsY: Int = 22
) {
    private var lastDirX = 0 // -1: Left, +1: Right, 0: Init
    private var lastDirY = 0 // -1: Down, +1: Up, 0: Init

    fun processSegment(dx: Int, dy: Int): Pair<Int, Int> {
        var compX = 0
        var compY = 0

        val currentDirX = if (dx > 0) 1 else if (dx < 0) -1 else lastDirX
        val currentDirY = if (dy > 0) 1 else if (dy < 0) -1 else lastDirY

        if (currentDirX != 0 && currentDirX != lastDirX && lastDirX != 0) {
            compX = currentDirX * backlashStepsX
        }
        if (currentDirY != 0 && currentDirY != lastDirY && lastDirY != 0) {
            compY = currentDirY * backlashStepsY
        }

        lastDirX = currentDirX
        lastDirY = currentDirY

        return Pair(compX, compY)
    }
}
```

---

### B. Top-to-Bottom Directional Path Sorter (Anti-Smudge Algorithm)
Prevents the carriage and pen body from dragging across wet ballpoint ink.

* **Sort Rule:** Group disconnected vector strokes into spatial horizontal bands ($10\text{ mm}$ height).
* Sort segments strictly by:
  $$\text{Priority}(S) = \max(S.\text{start}.y, S.\text{end}.y) \quad \text{[Descending order: High Y to Low Y]}$$
* Within each band, order segments using a greedy nearest-neighbor walk to minimize empty transit distance.

---

### C. Ramer-Douglas-Peucker (RDP) Vector Simplification
Decimates redundant collinear vertices, shrinking network packet transfer by $>70\%$:

```kotlin
fun simplifyRdp(points: List<Point2D>, epsilon: Float = 0.15f): List<Point2D> {
    if (points.size < 3) return points

    var dmax = 0.0f
    var index = 0
    val end = points.size - 1

    for (i in 1 until end) {
        val d = perpendicularDistance(points[i], points[0], points[end])
        if (d > dmax) {
            index = i
            dmax = d
        }
    }

    return if (dmax > epsilon) {
        val recResults1 = simplifyRdp(points.subList(0, index + 1), epsilon)
        val recResults2 = simplifyRdp(points.subList(index, points.size), epsilon)
        recResults1.dropLast(1) + recResults2
    } else {
        listOf(points.first(), points.last())
    }
}
```

---

### D. Analog Z-Axis Pressure Modulation (Ballpoint Shading)
Maps stroke darkness directly to Z-axis stepper penetration depth:

```kotlin
fun calculateZDepth(luminance: Float): Float {
    // luminance: 0.0 (Pure Black) to 1.0 (Pure White)
    return when {
        luminance < 0.2f -> -0.8f // Heavy pressure: compresses ball, wide stroke
        luminance < 0.5f -> -0.4f // Medium pressure: standard line
        luminance < 0.8f ->  0.0f // Light pressure: hair-thin trace
        else             ->  5.0f // Pen Lift (Transit height)
    }
}
```
