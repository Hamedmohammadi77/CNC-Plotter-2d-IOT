#include <WiFi.h>
#include <WebServer.h>
#include <Stepper.h>
#include <Preferences.h>

const int stepsPerRevolution = 2048;

// Pin sequence for ULN2003: IN1, IN3, IN2, IN4
Stepper motorX(stepsPerRevolution, 15, 17, 16, 18);
Stepper motorY(stepsPerRevolution, 8, 10, 9, 11);
Stepper motorZ(stepsPerRevolution, 4, 6, 5, 7);

// Dynamic limits: centered at (0, 0) -> Range is [-maxRange, +maxRange]
long maxRangeX = 2000;
long maxRangeY = 2000;

Preferences prefs;
float stepsPerMmX = 25.0;
float stepsPerMmY = 25.0;
int penUpPos = 0;
int penDownPos = 35;

long currentStepX = 0;
long currentStepY = 0;
long currentStepZ = 0;
bool isPenDown = false;
volatile bool abortPlot = false;

const char* ssid = "ESP32-CNC-Plotter";
const char* password = "password123";

WebServer server(80);

void turnOffCoils() {
  const int pins[] = { 15, 16, 17, 18, 8, 9, 10, 11, 4, 5, 6, 7 };
  for (int p : pins) {
    pinMode(p, OUTPUT);
    digitalWrite(p, LOW);
  }
}

void movePenRawSteps(int steps) {
  motorZ.step(steps);
  currentStepZ += steps;
  turnOffCoils();
}

void setPen(bool down) {
  int targetZ = down ? penDownPos : penUpPos;
  long deltaZ = targetZ - currentStepZ;
  if (deltaZ != 0) {
    motorZ.step(deltaZ);
    currentStepZ = targetZ;
    delay(50);
  }
  isPenDown = down;
  turnOffCoils();
}

// Clean Bresenham: Does NOT call server.handleClient() re-entrantly
void moveSimultaneousSteps(long targetX, long targetY) {
  targetX = constrain(targetX, -maxRangeX, maxRangeX);
  targetY = constrain(targetY, -maxRangeY, maxRangeY);

  long dx = abs(targetX - currentStepX);
  long dy = abs(targetY - currentStepY);
  long sx = (currentStepX < targetX) ? 1 : -1;
  long sy = (currentStepY < targetY) ? 1 : -1;
  long err = dx - dy;

  while (currentStepX != targetX || currentStepY != targetY) {
    yield();  // Resets watchdog timer safely
    if (abortPlot) break;

    long e2 = 2 * err;
    if (e2 > -dy) {
      err -= dy;
      motorX.step(sx);
      currentStepX += sx;
    }
    if (e2 < dx) {
      err += dx;
      motorY.step(sy);
      currentStepY += sy;
    }
  }
  turnOffCoils();
}

void executeChunk(String data) {
  abortPlot = false;
  int startIdx = 0;

  while (startIdx < data.length() && !abortPlot) {
    int endIdx = data.indexOf(';', startIdx);
    if (endIdx == -1) endIdx = data.length();

    String cmd = data.substring(startIdx, endIdx);
    cmd.trim();
    startIdx = endIdx + 1;

    if (cmd.startsWith("U")) {
      setPen(false);
    } else if (cmd.startsWith("D")) {
      setPen(true);
    } else if (cmd.startsWith("M")) {
      int s1 = cmd.indexOf(' ');
      int s2 = cmd.indexOf(' ', s1 + 1);
      if (s1 != -1 && s2 != -1) {
        long x = cmd.substring(s1 + 1, s2).toInt();
        long y = cmd.substring(s2 + 1).toInt();
        moveSimultaneousSteps(x, y);
      }
    } else if (cmd.startsWith("H")) {
      safeReturnHome();
    }
  }
}

void handlePlotChunk() {
  if (server.hasArg("plain")) {
    String chunk = server.arg("plain");
    executeChunk(chunk);
  }
  server.send(200, "text/plain", "ACK");
}

void moveXOnly(long targetX) {
  targetX = constrain(targetX, -maxRangeX, maxRangeX);
  long delta = targetX - currentStepX;
  motorX.step(delta);
  currentStepX = targetX;
  turnOffCoils();
}

void moveYOnly(long targetY) {
  targetY = constrain(targetY, -maxRangeY, maxRangeY);
  long delta = targetY - currentStepY;
  motorY.step(delta);
  currentStepY = targetY;
  turnOffCoils();
}

void safeReturnHome() {
  setPen(false);
  delay(80);
  moveXOnly(0);
  delay(60);
  moveYOnly(0);
  turnOffCoils();
}

void hardStopAutoZero() {
  setPen(false);
  motorX.step(300);
  motorY.step(300);
  currentStepX = 0;
  currentStepY = 0;
  turnOffCoils();
}

void executeGCode(String data) {
  executeChunk(data);
  safeReturnHome();
}

// ================= COMPLETE HTML & JAVASCRIPT =================
const char HTML_PAGE[] PROGMEM = R"rawliteral(
<!DOCTYPE html>
<html>
<head>
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>ESP32 CNC Plotter Studio</title>
  <style>
    body { font-family: Arial, sans-serif; background: #eef2f7; text-align: center; margin: 0; padding: 15px; }
    .card { background: white; max-width: 520px; margin: auto; padding: 20px; border-radius: 12px; box-shadow: 0 4px 15px rgba(0,0,0,0.12); }
    canvas { border: 2px solid #007bff; background: #fff; touch-action: none; border-radius: 6px; cursor: crosshair; }
    button { padding: 9px 13px; font-size: 14px; margin: 3px; background: #007bff; color: white; border: none; border-radius: 6px; cursor: pointer; }
    button:hover { background: #0056b3; }
    .btn-green { background: #28a745; font-weight: bold; width: 100%; padding: 12px; font-size: 16px; margin-top: 8px; }
    .btn-green:hover { background: #1e7e34; }
    .btn-red { background: #dc3545; font-weight: bold; }
    .btn-red:hover { background: #bd2130; }
    .btn-warn { background: #ff9800; }
    .btn-warn:hover { background: #e68900; }
    .mode-tab { padding: 10px 18px; font-size: 15px; font-weight: bold; background: #e9ecef; color: #495057; border: 1px solid #ced4da; border-radius: 6px; cursor: pointer; margin: 0 4px; }
    .mode-tab.active { background: #007bff; color: white; border-color: #007bff; }
    .section { border-top: 1px solid #ddd; margin-top: 15px; padding-top: 12px; text-align: left; }
    .section-title { font-weight: bold; margin-bottom: 8px; color: #333; display: block; text-align: center; }
    .jog-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 5px; max-width: 250px; margin: 10px auto; }
    .row { display: flex; justify-content: center; align-items: center; gap: 8px; margin-bottom: 8px; flex-wrap: wrap; }
    input[type=number] { width: 75px; padding: 6px; font-size: 15px; text-align: center; border: 1px solid #ccc; border-radius: 4px; }
    input[type=range] { vertical-align: middle; }
    .status-box { background: #f8f9fa; border: 1px solid #ced4da; padding: 10px; border-radius: 6px; font-size: 0.9em; margin-top: 12px; text-align: center; font-weight: bold; }
    .progress-bar-bg { background: #e9ecef; border-radius: 8px; height: 16px; width: 100%; margin-top: 8px; overflow: hidden; }
    .progress-bar-fill { background: #28a745; height: 100%; width: 0%; transition: width 0.2s; }
  </style>
</head>
<body>
  <div class="card">
    <h2>ESP32 CNC Plotter</h2>
    <div style="font-size: 0.85em; color: #666; margin-bottom: 12px;">(0,0) Center | Range: &plusmn;<span id="dispRange">2000</span> steps</div>

    <!-- Mode Selector Tabs -->
    <div style="margin-bottom: 15px;">
      <button id="tabDraw" class="mode-tab active" onclick="switchMode('draw')">✏️ Freehand Draw</button>
      <button id="tabImg" class="mode-tab" onclick="switchMode('img')">🖼️ Image Studio</button>
    </div>

    <!-- MODE 1: FREEHAND DRAWING CONTROLS -->
    <div id="drawControls">
      <div style="font-size: 0.9em; color: #495057; margin-bottom: 6px;">Draw directly on the pad below with finger or mouse:</div>
      <button onclick="clearCanvas()">Clear Pad</button>
      <button class="btn-green" onclick="startFreehandPlot()">PLOT FREEHAND DRAWING ON PAPER</button>
    </div>

    <!-- MODE 2: IMAGE SILHOUETTE CONTROLS -->
    <div id="imgControls" style="display: none;">
      <div style="text-align: center; margin-bottom: 8px;">
        <input type="file" id="imgInput" accept="image/*" style="font-size: 13px;">
      </div>
      <div class="row">
        <span>B&amp;W Threshold:</span>
        <input type="range" id="bwThresh" min="30" max="230" value="125" oninput="processImage()">
        <span id="threshVal">125</span>
      </div>
      <div class="row">
        <span>Line Density:</span>
        <input type="number" id="numLines" value="50" min="20" max="100" onchange="processImage()">
        <span>Lines</span>
      </div>
      <button class="btn-green" onclick="startImagePlot()">PLOT IMAGE SILHOUETTE ON PAPER</button>
    </div>

    <!-- Interactive Canvas & Progress -->
    <div style="margin-top: 12px;">
      <canvas id="canvas" width="280" height="280"></canvas>
      <div class="progress-bar-bg"><div class="progress-bar-fill" id="progFill"></div></div>
    </div>

    <!-- Range Limits -->
    <div class="section">
      <span class="section-title">Range from Center (&plusmn; steps)</span>
      <div class="row">
        &plusmn;X: <input type="number" id="limitX" value="2000">
        &plusmn;Y: <input type="number" id="limitY" value="2000">
        <button onclick="saveLimits()">Save Range</button>
      </div>
    </div>

    <!-- Pen Z-Axis Height Calibration -->
    <div class="section">
      <span class="section-title">Pen (Z-Axis) Height Calibration</span>
      <div style="text-align: center; margin-bottom: 8px;">
        <button onclick="nudgePen(5)">+5</button>
        <button onclick="nudgePen(-5)">-5</button>
        <button onclick="nudgePen(25)">+25</button>
        <button onclick="nudgePen(-25)">-25</button>
      </div>
      <div style="text-align: center; margin-bottom: 8px;">
        <button class="btn-warn" onclick="savePen('up')">Save as UP</button>
        <button class="btn-warn" onclick="savePen('down')">Save as DOWN</button>
      </div>
      <div style="text-align: center;">
        <button onclick="testPen('up')">Test UP</button>
        <button onclick="testPen('down')">Test DOWN</button>
      </div>
    </div>

    <!-- Manual Jogging & Zeroing -->
    <div class="section">
      <span class="section-title">Manual Jogging &amp; Calibration</span>
      <div class="jog-grid">
        <div></div>
        <button onclick="jog('y', 1)">+Y</button>
        <div></div>
        <button onclick="jog('x', -1)">-X</button>
        <button class="btn-warn" onclick="sendHome()">(0,0)</button>
        <button onclick="jog('x', 1)">+X</button>
        <div></div>
        <button onclick="jog('y', -1)">-Y</button>
        <div></div>
      </div>
      <div style="text-align: center; margin-top: 8px;">
        <button class="btn-warn" onclick="setZero()">Set Current as (0,0)</button>
        <button class="btn-red" onclick="abortPlotJob()">EMERGENCY STOP</button>
      </div>
    </div>

    <div class="status-box" id="status">Position: X: 0 | Y: 0 | Pen: UP</div>
  </div>

  <script>
    const canvas = document.getElementById('canvas');
    const ctx = canvas.getContext('2d');
    let currentLimX = 2000;
    let currentLimY = 2000;
    let isStreaming = false;
    let activeMode = 'draw'; // 'draw' or 'img'

    // Data structures
    let userPaths = [];      // Freehand strokes: [ [ {cx, cy}, ... ], ... ]
    let currentStroke = [];
    let isDrawing = false;
    let imageStrokes = [];   // Pre-compiled image chunks
    let loadedImage = null;

    function drawGrid() {
      ctx.strokeStyle = '#e0e0e0';
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(140, 0); ctx.lineTo(140, 280);
      ctx.moveTo(0, 140); ctx.lineTo(280, 140);
      ctx.stroke();
      ctx.fillStyle = '#007bff';
      ctx.beginPath();
      ctx.arc(140, 140, 3, 0, 2 * Math.PI);
      ctx.fill();
    }
    drawGrid();

    function switchMode(mode) {
      activeMode = mode;
      document.getElementById('tabDraw').className = 'mode-tab' + (mode === 'draw' ? ' active' : '');
      document.getElementById('tabImg').className = 'mode-tab' + (mode === 'img' ? ' active' : '');
      document.getElementById('drawControls').style.display = (mode === 'draw') ? 'block' : 'none';
      document.getElementById('imgControls').style.display = (mode === 'img') ? 'block' : 'none';
      clearCanvas();
    }

    function clearCanvas() {
      ctx.clearRect(0, 0, canvas.width, canvas.height);
      drawGrid();
      userPaths = [];
      imageStrokes = [];
      document.getElementById('progFill').style.width = '0%';
      document.getElementById('status').innerText = (activeMode === 'draw') ? "Pad ready. Draw something!" : "Image studio ready.";
    }

    function getCanvasCoords(e) {
      const rect = canvas.getBoundingClientRect();
      const clientX = e.touches ? e.touches[0].clientX : e.clientX;
      const clientY = e.touches ? e.touches[0].clientY : e.clientY;
      return {
        cx: Math.round(clientX - rect.left),
        cy: Math.round(clientY - rect.top)
      };
    }

    // Touch & Mouse Drawing Events
    function startDraw(e) {
      if (activeMode !== 'draw' || isStreaming) return;
      isDrawing = true;
      currentStroke = [];
      const pt = getCanvasCoords(e);
      currentStroke.push(pt);

      ctx.strokeStyle = '#111';
      ctx.lineWidth = 2.5;
      ctx.lineCap = 'round';
      ctx.beginPath();
      ctx.moveTo(pt.cx, pt.cy);
      e.preventDefault();
    }

    function moveDraw(e) {
      if (!isDrawing || activeMode !== 'draw') return;
      const pt = getCanvasCoords(e);
      currentStroke.push(pt);
      ctx.lineTo(pt.cx, pt.cy);
      ctx.stroke();
      e.preventDefault();
    }

    function stopDraw(e) {
      if (!isDrawing) return;
      isDrawing = false;
      if (currentStroke.length > 0) {
        userPaths.push(currentStroke);
      }
    }

    canvas.addEventListener('mousedown', startDraw);
    canvas.addEventListener('mousemove', moveDraw);
    window.addEventListener('mouseup', stopDraw);
    canvas.addEventListener('touchstart', startDraw, { passive: false });
    canvas.addEventListener('touchmove', moveDraw, { passive: false });
    window.addEventListener('touchend', stopDraw);

    // Freehand to Safe Chunks
    function startFreehandPlot() {
      if (userPaths.length === 0) return alert("Please draw something on the pad first!");

      let chunks = [];
      userPaths.forEach(stroke => {
        if (stroke.length === 0) return;

        // Step coordinates centered at (0, 0)
        let s0X = Math.round(((stroke[0].cx - 140) / 140) * currentLimX);
        let s0Y = Math.round(((140 - stroke[0].cy) / 140) * currentLimY);

        // One stroke = Travel UP -> Drop Pen -> Draw stroke points -> Lift Pen
        let gcode = `U;M ${s0X} ${s0Y};D;`;
        for (let i = 1; i < stroke.length; i++) {
          let sx = Math.round(((stroke[i].cx - 140) / 140) * currentLimX);
          let sy = Math.round(((140 - stroke[i].cy) / 140) * currentLimY);
          gcode += `M ${sx} ${sy};`;
        }
        gcode += "U;";
        chunks.push(gcode);
      });

      streamChunks(chunks, "Freehand Drawing");
    }

    // Image Loader & Silhouette Processor
    document.getElementById('imgInput').addEventListener('change', function(e) {
      if (!e.target.files || e.target.files.length === 0) return;
      const reader = new FileReader();
      reader.onload = function(evt) {
        loadedImage = new Image();
        loadedImage.onload = function() { processImage(); };
        loadedImage.src = evt.target.result;
      };
      reader.readAsDataURL(e.target.files[0]);
    });

    function processImage() {
      if (!loadedImage) return;

      const thresh = parseInt(document.getElementById('bwThresh').value);
      document.getElementById('threshVal').innerText = thresh;
      const numLines = parseInt(document.getElementById('numLines').value) || 50;
      const samplesPerLine = 160;

      const offCanvas = document.createElement('canvas');
      offCanvas.width = samplesPerLine;
      offCanvas.height = numLines;
      const offCtx = offCanvas.getContext('2d');
      offCtx.drawImage(loadedImage, 0, 0, samplesPerLine, numLines);
      const imgData = offCtx.getImageData(0, 0, samplesPerLine, numLines).data;

      clearCanvas();
      ctx.strokeStyle = '#000';
      ctx.lineWidth = 2.0;

      imageStrokes = [];

      for (let line = 0; line < numLines; line++) {
        let normY = 1.0 - (line / (numLines - 1)) * 2.0;
        let ySteps = Math.round(normY * (currentLimY * 0.85));
        let sweepForward = (line % 2 === 0);

        let inBlackSpan = false;
        let spanStartIdx = 0;

        for (let s = 0; s < samplesPerLine; s++) {
          let sampleIdx = sweepForward ? s : (samplesPerLine - 1 - s);
          let pixelOffset = (line * samplesPerLine + sampleIdx) * 4;
          let r = imgData[pixelOffset];
          let g = imgData[pixelOffset + 1];
          let b = imgData[pixelOffset + 2];
          let luminance = 0.299 * r + 0.587 * g + 0.114 * b;
          let isBlack = (luminance < thresh);

          if (isBlack && !inBlackSpan) {
            inBlackSpan = true;
            spanStartIdx = sampleIdx;
          } else if (!isBlack && inBlackSpan) {
            inBlackSpan = false;
            addImageStroke(spanStartIdx, sampleIdx - 1, ySteps, samplesPerLine);
          }
        }
        if (inBlackSpan) {
          addImageStroke(spanStartIdx, sweepForward ? (samplesPerLine - 1) : 0, ySteps, samplesPerLine);
        }
      }

      document.getElementById('status').innerText = `Silhouette Ready: ${imageStrokes.length} line segments.`;
    }

    function addImageStroke(startIdx, endIdx, ySteps, samplesPerLine) {
      let normX1 = (startIdx / (samplesPerLine - 1)) * 2.0 - 1.0;
      let normX2 = (endIdx / (samplesPerLine - 1)) * 2.0 - 1.0;

      let x1Steps = Math.round(normX1 * (currentLimX * 0.85));
      let x2Steps = Math.round(normX2 * (currentLimX * 0.85));

      imageStrokes.push(`U;M ${x1Steps} ${ySteps};D;M ${x2Steps} ${ySteps};U;`);

      let sx1 = 140 + (x1Steps / currentLimX) * 140;
      let sx2 = 140 + (x2Steps / currentLimX) * 140;
      let sy = 140 - (ySteps / currentLimY) * 140;

      ctx.beginPath();
      ctx.moveTo(sx1, sy);
      ctx.lineTo(sx2, sy);
      ctx.stroke();
    }

    function startImagePlot() {
      if (imageStrokes.length === 0) return alert("Select an image first!");
      streamChunks(imageStrokes, "Image Silhouette");
    }

    // Unified Reliable Streamer (Works for both Freehand & Image)
    async function streamChunks(chunks, jobName) {
      if (isStreaming) return;
      isStreaming = true; // Auto-pauses /status polling!

      const total = chunks.length;
      document.getElementById('status').innerText = `Starting ${jobName}...`;

      await fetch('/plotchunk', { method: 'POST', body: "U;" });

      for (let i = 0; i < total; i++) {
        if (!isStreaming) break; // Emergency Stop

        let percent = Math.round(((i + 1) / total) * 100);
        document.getElementById('progFill').style.width = percent + '%';
        document.getElementById('status').innerText = `Plotting Stroke ${i + 1} of ${total} (${percent}%)...`;

        let success = false;
        for (let retry = 0; retry < 3; retry++) {
          try {
            const res = await fetch('/plotchunk', {
              method: 'POST',
              headers: { 'Content-Type': 'text/plain' },
              body: chunks[i]
            });
            if (res.ok) {
              success = true;
              break;
            }
          } catch (err) {
            console.log(`Retry ${retry + 1} on stroke ${i + 1}...`);
            await new Promise(r => setTimeout(r, 400));
          }
        }

        if (!success) {
          document.getElementById('status').innerText = "Communication error on stroke " + (i + 1);
          isStreaming = false;
          return;
        }
      }

      if (isStreaming) {
        document.getElementById('status').innerText = "Returning Home to (0,0)...";
        await fetch('/home');
        document.getElementById('status').innerText = `${jobName} Finished at (0, 0)!`;
      }
      isStreaming = false;
    }

    function abortPlotJob() {
      isStreaming = false;
      fetch('/stop').then(() => {
        document.getElementById('status').innerText = "EMERGENCY STOP TRIGGERED!";
        document.getElementById('progFill').style.width = '0%';
      });
    }

    function saveLimits() {
      const x = document.getElementById('limitX').value;
      const y = document.getElementById('limitY').value;
      fetch(`/setlimits?x=${x}&y=${y}`).then(() => {
        currentLimX = parseInt(x);
        currentLimY = parseInt(y);
        document.getElementById('dispRange').innerText = x;
        clearCanvas();
      });
    }

    function nudgePen(steps) { fetch(`/nudgepen?steps=${steps}`).then(r => r.text()).then(m => document.getElementById('status').innerText = m); }
    function savePen(type) { fetch(`/savepen?type=${type}`).then(r => r.text()).then(m => document.getElementById('status').innerText = m); }
    function testPen(type) { fetch(`/testpen?type=${type}`).then(r => r.text()).then(m => document.getElementById('status').innerText = m); }
    function jog(axis, dir) { fetch(`/jog?axis=${axis}&steps=${dir * 100}`); }
    function setZero() { fetch('/setzero'); }
    function sendHome() { fetch('/home'); }

    function updateStatusUI() {
      if (isStreaming) return; // Prevent socket collision during active plot
      fetch('/status').then(res => res.json()).then(d => {
        document.getElementById('status').innerText = `Position: X: ${d.x} | Y: ${d.y} | Pen: ${d.pen ? 'DOWN' : 'UP'}`;
      }).catch(() => {});
    }
    setInterval(updateStatusUI, 3000);
  </script>
</body>
</html>
)rawliteral";

void handleStatus() {
  String json = "{\"x\":" + String(currentStepX) + ",\"y\":" + String(currentStepY) + ",\"pen\":" + (isPenDown ? "true" : "false") + ",\"limX\":" + String(maxRangeX) + ",\"limY\":" + String(maxRangeY) + "}";
  server.send(200, "application/json", json);
}

void handleSetLimits() {
  if (server.hasArg("x") && server.hasArg("y")) {
    maxRangeX = abs(server.arg("x").toInt());
    maxRangeY = abs(server.arg("y").toInt());
    prefs.begin("cnc", false);
    prefs.putLong("limX", maxRangeX);
    prefs.putLong("limY", maxRangeY);
    prefs.end();
    server.send(200, "text/plain", "Center Range set: &plusmn;" + String(maxRangeX) + " steps");
    return;
  }
  server.send(400, "text/plain", "Missing args");
}

void handleNudgePen() {
  if (server.hasArg("steps")) {
    int steps = server.arg("steps").toInt();
    movePenRawSteps(steps);
    server.send(200, "text/plain", "Nudged Pen by " + String(steps) + " steps (Current Z: " + String(currentStepZ) + ")");
    return;
  }
  server.send(400, "text/plain", "Missing steps");
}

void handleSavePen() {
  if (server.hasArg("type")) {
    String type = server.arg("type");
    prefs.begin("cnc", false);
    if (type == "up") {
      penUpPos = currentStepZ;
      prefs.putInt("penUp", penUpPos);
      server.send(200, "text/plain", "Saved Pen UP height as " + String(penUpPos) + " steps");
    } else {
      penDownPos = currentStepZ;
      prefs.putInt("penDown", penDownPos);
      server.send(200, "text/plain", "Saved Pen DOWN height as " + String(penDownPos) + " steps");
    }
    prefs.end();
    return;
  }
  server.send(400, "text/plain", "Missing type");
}

void handleTestPen() {
  if (server.hasArg("type")) {
    String type = server.arg("type");
    setPen(type == "down");
    type.toUpperCase();
    server.send(200, "text/plain", "Pen moved to " + type + " position");
    return;
  }
  server.send(400, "text/plain", "Missing type");
}

void handleGoTo() {
  if (server.hasArg("x") && server.hasArg("y")) {
    float xVal = server.arg("x").toFloat();
    float yVal = server.arg("y").toFloat();
    String unit = server.hasArg("unit") ? server.arg("unit") : "steps";

    long targetX = (unit == "mm") ? round(xVal * stepsPerMmX) : round(xVal);
    long targetY = (unit == "mm") ? round(yVal * stepsPerMmY) : round(yVal);

    moveSimultaneousSteps(targetX, targetY);
    server.send(200, "text/plain", "Moved to (" + String(xVal) + ", " + String(yVal) + ")");
    return;
  }
  server.send(400, "text/plain", "Missing coordinates");
}

void handleJog() {
  if (server.hasArg("axis") && server.hasArg("steps")) {
    char axis = server.arg("axis").charAt(0);
    long steps = server.arg("steps").toInt();

    if (axis == 'x' || axis == 'X') {
      moveXOnly(currentStepX + steps);
    } else if (axis == 'y' || axis == 'Y') {
      moveYOnly(currentStepY + steps);
    }
    server.send(200, "text/plain", "Jogged " + String(axis));
    return;
  }
  server.send(400, "text/plain", "Missing args");
}

void handleSetFactors() {
  if (server.hasArg("axis") && server.hasArg("val")) {
    char axis = server.arg("axis").charAt(0);
    float val = server.arg("val").toFloat();

    prefs.begin("cnc", false);
    if (axis == 'x' || axis == 'X') {
      stepsPerMmX = val;
      prefs.putFloat("sx", stepsPerMmX);
    } else if (axis == 'y' || axis == 'Y') {
      stepsPerMmY = val;
      prefs.putFloat("sy", stepsPerMmY);
    }
    prefs.end();

    server.send(200, "text/plain", "Updated " + String(axis) + " factor to " + String(val));
    return;
  }
  server.send(400, "text/plain", "Missing args");
}

void handleSetZero() {
  currentStepX = 0;
  currentStepY = 0;
  currentStepZ = penUpPos;
  turnOffCoils();
  server.send(200, "text/plain", "Center Origin set as (0,0)");
}

void handleHome() {
  safeReturnHome();
  server.send(200, "text/plain", "Returned to Center (0,0)");
}

void handleAutoZero() {
  hardStopAutoZero();
  server.send(200, "text/plain", "Calibrated to (0,0) via bumpers");
}

void handleStop() {
  abortPlot = true;
  setPen(false);
  turnOffCoils();
  server.send(200, "text/plain", "Stopped");
}

void handlePlot() {
  if (server.hasArg("plain")) {
    String gcode = server.arg("plain");
    executeGCode(gcode);
  }
  server.send(200, "text/plain", "OK");
}

// ================= SETUP & LOOP =================

void setup() {
  Serial.begin(115200);

  prefs.begin("cnc", true);
  penUpPos = prefs.getInt("penUp", 0);
  penDownPos = prefs.getInt("penDown", 35);
  stepsPerMmX = prefs.getFloat("sx", 25.0);
  stepsPerMmY = prefs.getFloat("sy", 25.0);
  maxRangeX = prefs.getLong("limX", 2000);
  maxRangeY = prefs.getLong("limY", 2000);
  prefs.end();

  currentStepZ = penUpPos;

  motorX.setSpeed(14);
  motorY.setSpeed(14);
  motorZ.setSpeed(14);

  turnOffCoils();

  WiFi.softAP(ssid, password);
  Serial.println("\n--- ESP32 Centered CNC Plotter Online ---");
  Serial.print("Wi-Fi: ");
  Serial.println(ssid);
  Serial.print("Webpage: http://");
  Serial.println(WiFi.softAPIP());

  server.on("/", HTTP_GET, []() {
    server.send_P(200, "text/html", HTML_PAGE);
  });
  server.on("/status", HTTP_GET, handleStatus);
  server.on("/plotchunk", HTTP_POST, handlePlotChunk);
  server.on("/plot", HTTP_POST, handlePlot);
  server.on("/goto", HTTP_GET, handleGoTo);
  server.on("/jog", HTTP_GET, handleJog);
  server.on("/home", HTTP_GET, handleHome);
  server.on("/stop", HTTP_GET, handleStop);
  server.on("/setzero", HTTP_GET, handleSetZero);
  server.on("/autozero", HTTP_GET, handleAutoZero);
  server.on("/nudgepen", HTTP_GET, handleNudgePen);
  server.on("/savepen", HTTP_GET, handleSavePen);
  server.on("/testpen", HTTP_GET, handleTestPen);
  server.on("/setfactors", HTTP_GET, handleSetFactors);
  server.on("/setlimits", HTTP_GET, handleSetLimits);

  server.begin();
  
}

void loop() {
  server.handleClient();
}