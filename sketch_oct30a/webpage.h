#pragma once
#include <Arduino.h>

const char HTML_PAGE[] PROGMEM = R"rawliteral(
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1.0">
  <title>ESP32 CNC Plotter Studio</title>
  <style>
    * {
      box-sizing: border-box;
    }
    body {
      font-family: Arial, sans-serif;
      background: #eef2f7;
      text-align: center;
      margin: 0;
      padding: 15px;
    }
    .card {
      background: #ffffff;
      max-width: 520px;
      margin: 0 auto;
      padding: 20px;
      border-radius: 12px;
      box-shadow: 0 4px 15px rgba(0, 0, 0, 0.12);
    }
    h2 {
      margin-top: 0;
      margin-bottom: 6px;
      color: #212529;
    }
    .subtitle {
      font-size: 0.85em;
      color: #6c757d;
      margin-bottom: 14px;
    }
    .tabs-row {
      display: flex;
      justify-content: center;
      gap: 8px;
      margin-bottom: 14px;
    }
    .mode-tab {
      flex: 1;
      padding: 10px 14px;
      font-size: 15px;
      font-weight: bold;
      background: #e9ecef;
      color: #495057;
      border: 1px solid #ced4da;
      border-radius: 6px;
      cursor: pointer;
      transition: all 0.2s ease-in-out;
    }
    .mode-tab.active {
      background: #007bff;
      color: #ffffff;
      border-color: #007bff;
    }
    canvas {
      border: 2px solid #007bff;
      background: #ffffff;
      touch-action: none;
      border-radius: 6px;
      cursor: crosshair;
      display: block;
      margin: 0 auto;
    }
    button {
      padding: 9px 13px;
      font-size: 14px;
      margin: 3px;
      background: #007bff;
      color: #ffffff;
      border: none;
      border-radius: 6px;
      cursor: pointer;
      transition: background 0.2s;
    }
    button:hover {
      background: #0056b3;
    }
    .btn-green {
      background: #28a745;
      font-weight: bold;
      width: 100%;
      padding: 12px;
      font-size: 16px;
      margin-top: 8px;
    }
    .btn-green:hover {
      background: #1e7e34;
    }
    .btn-red {
      background: #dc3545;
      font-weight: bold;
    }
    .btn-red:hover {
      background: #bd2130;
    }
    .btn-warn {
      background: #ff9800;
    }
    .btn-warn:hover {
      background: #e68900;
    }
    .section {
      border-top: 1px solid #dee2e6;
      margin-top: 15px;
      padding-top: 12px;
      text-align: left;
    }
    .section-title {
      font-weight: bold;
      margin-bottom: 8px;
      color: #343a40;
      display: block;
      text-align: center;
    }
    .row {
      display: flex;
      justify-content: center;
      align-items: center;
      gap: 8px;
      margin-bottom: 8px;
      flex-wrap: wrap;
    }
    input[type=number] {
      width: 75px;
      padding: 6px;
      font-size: 15px;
      text-align: center;
      border: 1px solid #ced4da;
      border-radius: 4px;
    }
    input[type=range] {
      vertical-align: middle;
      cursor: pointer;
    }
    .badge {
      display: inline-block;
      min-width: 32px;
      padding: 3px 6px;
      font-size: 13px;
      font-weight: bold;
      color: #495057;
      background: #e9ecef;
      border-radius: 4px;
      text-align: center;
    }
    .jog-grid {
      display: grid;
      grid-template-columns: repeat(3, 1fr);
      gap: 5px;
      max-width: 250px;
      margin: 10px auto;
    }
    .status-box {
      background: #f8f9fa;
      border: 1px solid #ced4da;
      padding: 10px;
      border-radius: 6px;
      font-size: 0.9em;
      margin-top: 14px;
      text-align: center;
      font-weight: bold;
      color: #343a40;
    }
    .progress-bar-bg {
      background: #e9ecef;
      border-radius: 8px;
      height: 16px;
      width: 100%;
      margin-top: 10px;
      overflow: hidden;
    }
    .progress-bar-fill {
      background: #28a745;
      height: 100%;
      width: 0%;
      transition: width 0.2s ease-in-out;
    }
  </style>
</head>
<body>
  <div class="card">
    <h2>ESP32 CNC Plotter</h2>
    <div class="subtitle">(0,0) Center | Range: &plusmn;<span id="dispRange">2000</span> steps</div>

    <!-- Mode Selector Tabs -->
    <div class="tabs-row">
      <button id="tabDraw" class="mode-tab active" onclick="switchMode('draw')">✏️ Freehand Draw</button>
      <button id="tabImg" class="mode-tab" onclick="switchMode('img')">🖼️ Image Studio</button>
    </div>

    <!-- TAB 1: FREEHAND DRAWING CONTROLS -->
    <div id="drawControls">
      <div style="font-size: 0.9em; color: #495057; margin-bottom: 6px;">
        Draw your design directly on the canvas below:
      </div>
      <button onclick="clearCanvas()">Clear Pad</button>
      <button class="btn-green" onclick="startFreehandPlot()">PLOT FREEHAND DRAWING ON PAPER</button>
    </div>

    <!-- TAB 2: IMAGE SILHOUETTE CONTROLS -->
    <div id="imgControls" style="display: none;">
      <div style="text-align: center; margin-bottom: 8px;">
        <input type="file" id="imgInput" accept="image/*" style="font-size: 13px;">
      </div>
      <div class="row">
        <span>B&amp;W Threshold:</span>
        <input type="range" id="bwThresh" min="30" max="230" value="125" oninput="processImage()">
        <span id="threshVal" class="badge">125</span>
      </div>
      <div class="row">
        <span>Line Density:</span>
        <input type="number" id="numLines" value="50" min="20" max="100" onchange="processImage()">
        <span>Lines</span>
      </div>
      <button class="btn-green" onclick="startImagePlot()">PLOT IMAGE SILHOUETTE ON PAPER</button>
    </div>

    <!-- Interactive Canvas & Progress Bar -->
    <div style="margin-top: 12px;">
      <canvas id="canvas" width="280" height="280"></canvas>
      <div class="progress-bar-bg">
        <div class="progress-bar-fill" id="progFill"></div>
      </div>
    </div>

    <!-- WORK ENVELOPE / RANGE LIMITS -->
    <div class="section">
      <span class="section-title">Work Envelope / Range Limits</span>
      <div class="row">
        <label for="limitX">&plusmn;X:</label>
        <input type="number" id="limitX" value="2000">
        <label for="limitY">&plusmn;Y:</label>
        <input type="number" id="limitY" value="2000">
        <button onclick="saveLimits()">Save Range</button>
      </div>
    </div>

    <!-- PEN Z-AXIS CALIBRATION -->
    <div class="section">
      <span class="section-title">Pen (Z-Axis) Height Calibration</span>
      <div style="text-align: center; margin-bottom: 8px;">
        <span>Nudge:</span>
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

    <!-- MANUAL JOGGING & ZEROING -->
    <div class="section">
      <span class="section-title">Manual Jogging &amp; Calibration</span>
      <div style="text-align: center; margin-bottom: 6px;">
        <span>Step Size:</span>
        <select id="jogStep" style="padding: 4px; font-size: 14px;">
          <option value="50">50 steps</option>
          <option value="100" selected>100 steps</option>
          <option value="250">250 steps</option>
          <option value="500">500 steps</option>
        </select>
      </div>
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

    <!-- Telemetry Status Bar -->
    <div class="status-box" id="status">Position: X: 0 | Y: 0 | Pen: UP</div>
  </div>

  <script>
    const canvas = document.getElementById('canvas');
    const ctx = canvas.getContext('2d');

    let currentLimX = 2000;
    let currentLimY = 2000;
    let isStreaming = false;
    let activeMode = 'draw';

    let userPaths = [];
    let currentStroke = [];
    let isDrawing = false;
    let imageStrokes = [];
    let loadedImage = null;

    // Draw coordinate axis crosshairs with center dot
    function drawGrid() {
      ctx.strokeStyle = '#e0e0e0';
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(140, 0);
      ctx.lineTo(140, 280);
      ctx.moveTo(0, 140);
      ctx.lineTo(280, 140);
      ctx.stroke();

      ctx.fillStyle = '#007bff';
      ctx.beginPath();
      ctx.arc(140, 140, 3, 0, 2 * Math.PI);
      ctx.fill();
    }
    drawGrid();

    // Switch between Freehand Drawing and Image Studio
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

    // Convert pointer event to canvas pixel coordinates
    function getCanvasCoords(e) {
      const rect = canvas.getBoundingClientRect();
      const clientX = e.touches ? e.touches[0].clientX : e.clientX;
      const clientY = e.touches ? e.touches[0].clientY : e.clientY;
      return {
        cx: Math.round(clientX - rect.left),
        cy: Math.round(clientY - rect.top)
      };
    }

    // Freehand Drawing Event Handlers
    function startDraw(e) {
      if (activeMode !== 'draw' || isStreaming) return;
      isDrawing = true;
      currentStroke = [];
      const pt = getCanvasCoords(e);
      currentStroke.push(pt);

      ctx.strokeStyle = '#111111';
      ctx.lineWidth = 2.5;
      ctx.lineCap = 'round';
      ctx.lineJoin = 'round';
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

    function stopDraw() {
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

    // Convert Freehand Paths into G-Code Chunk Packets
    function startFreehandPlot() {
      if (userPaths.length === 0) {
        return alert("Please draw something on the pad first!");
      }

      let chunks = [];
      userPaths.forEach(stroke => {
        if (stroke.length === 0) return;

        let s0X = Math.round(((stroke[0].cx - 140) / 140) * currentLimX);
        let s0Y = Math.round(((140 - stroke[0].cy) / 140) * currentLimY);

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

    // Image File Loader
    document.getElementById('imgInput').addEventListener('change', function(e) {
      if (!e.target.files || e.target.files.length === 0) return;
      const reader = new FileReader();
      reader.onload = function(evt) {
        loadedImage = new Image();
        loadedImage.onload = function() {
          processImage();
        };
        loadedImage.src = evt.target.result;
      };
      reader.readAsDataURL(e.target.files[0]);
    });

    // Process Image into Binarized Scanlines (Ignoring White Background)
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
      ctx.strokeStyle = '#000000';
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
      if (imageStrokes.length === 0) {
        return alert("Please select an image first!");
      }
      streamChunks(imageStrokes, "Image Silhouette");
    }

    // Unified Reliable Streamer (Eliminates HTTP Timeouts and Deadlocks)
    async function streamChunks(chunks, label) {
      if (isStreaming) return;
      isStreaming = true;

      const total = chunks.length;
      document.getElementById('status').innerText = `Starting ${label}...`;

      await fetch('/plotchunk', { method: 'POST', body: "U;" });

      for (let i = 0; i < total; i++) {
        if (!isStreaming) break;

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
            console.warn(`Retry ${retry + 1} on stroke ${i + 1}...`);
            await new Promise(resolve => setTimeout(resolve, 400));
          }
        }

        if (!success) {
          document.getElementById('status').innerText = `Error communicating on stroke ${i + 1}. Aborted.`;
          isStreaming = false;
          return;
        }
      }

      if (isStreaming) {
        document.getElementById('status').innerText = "Finishing and returning home to (0,0)...";
        await fetch('/home');
        document.getElementById('status').innerText = `${label} Completed Successfully at (0, 0)!`;
      }
      isStreaming = false;
    }

    // Hardware Actions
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

    function nudgePen(steps) {
      fetch(`/nudgepen?steps=${steps}`)
        .then(res => res.text())
        .then(msg => { document.getElementById('status').innerText = msg; });
    }

    function savePen(type) {
      fetch(`/savepen?type=${type}`)
        .then(res => res.text())
        .then(msg => { document.getElementById('status').innerText = msg; });
    }

    function testPen(type) {
      fetch(`/testpen?type=${type}`)
        .then(res => res.text())
        .then(msg => { document.getElementById('status').innerText = msg; })
        .catch(() => {});
    }

    function jog(axis, dir) {
      const stepVal = document.getElementById('jogStep').value;
      fetch(`/jog?axis=${axis}&steps=${dir * stepVal}`);
    }

    function setZero() {
      fetch('/setzero');
    }

    function sendHome() {
      fetch('/home');
    }

    // Telemetry Poller (Strictly paused during streaming to avoid socket collisions)
    function updateStatusUI() {
      if (isStreaming) return;
      fetch('/status')
        .then(res => res.json())
        .then(data => {
          document.getElementById('status').innerText = 
            `Position: X: ${data.x} | Y: ${data.y} | Pen: ${data.pen ? 'DOWN' : 'UP'}`;
        })
        .catch(() => {});
    }
    setInterval(updateStatusUI, 3000);
  </script>
</body>
</html>
)rawliteral";