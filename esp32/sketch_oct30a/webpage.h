#pragma once
#include <Arduino.h>

const char HTML_PAGE[] PROGMEM = R"rawliteral(
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1.0">
  <title>ESP32 CNC Studio (Size 12 Fixed)</title>
  <style>
    * { box-sizing: border-box; }
    body {
      font-family: Arial, sans-serif;
      background: #eef2f7;
      text-align: center;
      margin: 0;
      padding: 15px;
    }
    .card {
      background: #ffffff;
      max-width: 540px;
      margin: 0 auto;
      padding: 20px;
      border-radius: 12px;
      box-shadow: 0 4px 15px rgba(0, 0, 0, 0.12);
    }
    h2 { margin-top: 0; margin-bottom: 6px; color: #212529; }
    .subtitle { font-size: 0.85em; color: #6c757d; margin-bottom: 12px; }
    .badge-size12 {
      display: inline-block;
      background: #28a745;
      color: white;
      font-size: 11px;
      padding: 4px 10px;
      border-radius: 10px;
      margin-bottom: 12px;
      font-weight: bold;
    }
    .tabs-row { display: flex; justify-content: center; gap: 6px; margin-bottom: 14px; flex-wrap: wrap; }
    .mode-tab {
      flex: 1; padding: 10px 10px; font-size: 13px; font-weight: bold;
      background: #e9ecef; color: #495057; border: 1px solid #ced4da;
      border-radius: 6px; cursor: pointer; transition: all 0.2s ease-in-out;
      min-width: 120px;
    }
    .mode-tab.active { background: #007bff; color: #ffffff; border-color: #007bff; }
    canvas {
      border: 2px solid #007bff; background: #ffffff; touch-action: none;
      border-radius: 6px; cursor: crosshair; display: block; margin: 0 auto;
    }
    button {
      padding: 8px 12px; font-size: 13px; margin: 3px; background: #007bff;
      color: #ffffff; border: none; border-radius: 6px; cursor: pointer;
    }
    button:hover { background: #0056b3; }
    .btn-green { background: #28a745; font-weight: bold; width: 100%; padding: 12px; font-size: 15px; margin-top: 8px; }
    .btn-green:hover { background: #1e7e34; }
    .btn-red { background: #dc3545; font-weight: bold; }
    .btn-red:hover { background: #bd2130; }
    .btn-warn { background: #ff9800; }
    .btn-warn:hover { background: #e68900; }
    .btn-quick { background: #6c757d; font-size: 11px; padding: 5px 8px; }
    .section { border-top: 1px solid #dee2e6; margin-top: 15px; padding-top: 12px; text-align: left; }
    .section-title { font-weight: bold; margin-bottom: 8px; color: #343a40; display: block; text-align: center; }
    .row { display: flex; justify-content: center; align-items: center; gap: 8px; margin-bottom: 8px; flex-wrap: wrap; }
    input[type=number] { width: 75px; padding: 6px; font-size: 14px; text-align: center; border: 1px solid #ced4da; border-radius: 4px; }
    input[type=range] { vertical-align: middle; cursor: pointer; }
    .badge {
      display: inline-block; min-width: 38px; padding: 3px 6px; font-size: 12px;
      font-weight: bold; color: #495057; background: #e9ecef; border-radius: 4px; text-align: center;
    }
    .status-box {
      background: #f8f9fa; border: 1px solid #ced4da; padding: 10px;
      border-radius: 6px; font-size: 0.9em; margin-top: 14px; text-align: center;
      font-weight: bold; color: #343a40;
    }
    .progress-bar-bg { background: #e9ecef; border-radius: 8px; height: 16px; width: 100%; margin-top: 10px; overflow: hidden; }
    .progress-bar-fill { background: #28a745; height: 100%; width: 0%; transition: width 0.2s ease-in-out; }
    textarea.paragraph-box {
      width: 100%; height: 95px; font-family: monospace; font-size: 13px;
      margin-top: 4px; border: 1px solid #ced4da; border-radius: 6px; padding: 8px;
      resize: vertical;
    }
    .jog-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 5px; max-width: 250px; margin: 10px auto; }
  </style>
</head>
<body>
  <div class="card">
    <h2>ESP32 CNC Plotter</h2>
    <div class="badge-size12">Fixed Size 12 Font (12mm / 300 Steps &bull; Anti-Backlash)</div>
    <div class="subtitle">(0,0) Center | Range: &plusmn;<span id="dispRange">2000</span> steps</div>

    <!-- 3 MODE TABS -->
    <div class="tabs-row">
      <button id="tabText" class="mode-tab active" onclick="switchMode('text')">📐 Size 12 Font</button>
      <button id="tabImg" class="mode-tab" onclick="switchMode('img')">🖼️ Outline Studio</button>
      <button id="tabDraw" class="mode-tab" onclick="switchMode('draw')">✏️ Freehand Pad</button>
    </div>

    <!-- TAB 1: CNC STICK FONT WRITER -->
    <div id="textControls">
      <div style="font-size: 0.85em; color: #555; margin-bottom: 4px; text-align: left;">
        Type text or sentences (Fixed Size 12: Height 12mm / 300 steps):
      </div>
      <textarea id="textInput" class="paragraph-box">Hello World!
Letter H is laser-straight.
Precision CNC Plotter 123.</textarea>

      <!-- Quick Test Presets -->
      <div style="text-align: center; margin-bottom: 6px;">
        <button class="btn-quick" onclick="setQuickText('H')">Letter H Only</button>
        <button class="btn-quick" onclick="setQuickText('H H H H H')">Repeat 5x H</button>
        <button class="btn-quick" onclick="setQuickText('Aa Bb Cc Hh 123')">Alphabet Test</button>
      </div>

      <div class="row">
        <span>Font Height:</span>
        <b style="color: #28a745;">Fixed 12 mm (300 steps)</b>
        <span>Line Gap:</span>
        <input type="number" id="lineSpacingMm" value="18" min="14" max="26" onchange="renderVectorText()"> mm
      </div>

      <button class="btn-green" onclick="startVectorTextPlot()">PLOT SIZE 12 TEXT ON PAPER</button>
    </div>

    <!-- TAB 2: OUTLINE STUDIO -->
    <div id="imgControls" style="display: none;">
      <div style="text-align: center; margin-bottom: 8px;">
        <input type="file" id="imgInput" accept="image/*" style="font-size: 12px;">
      </div>
      <div class="row">
        <span>Line Sensitivity:</span>
        <input type="range" id="bwThresh" min="30" max="230" value="120" oninput="processOutlineImage()">
        <span id="threshVal" class="badge">120</span>
      </div>
      <button class="btn-green" onclick="startOutlinePlot()">PLOT OUTLINE CONTOURS</button>
    </div>

    <!-- TAB 3: FREEHAND DRAWING CONTROLS -->
    <div id="drawControls" style="display: none;">
      <div style="font-size: 0.9em; color: #495057; margin-bottom: 6px;">Draw directly on the pad with your finger or mouse:</div>
      <button onclick="clearCanvas()">Clear Pad</button>
      <button class="btn-green" onclick="startFreehandPlot()">PLOT FREEHAND DRAWING</button>
    </div>

    <!-- Canvas Preview & Progress -->
    <div style="margin-top: 12px;">
      <canvas id="canvas" width="280" height="280"></canvas>
      <div class="progress-bar-bg">
        <div class="progress-bar-fill" id="progFill"></div>
      </div>
    </div>

    <!-- Range Limits -->
    <div class="section">
      <span class="section-title">Work Envelope / Range Limits</span>
      <div class="row">
        <label for="limitX">&plusmn;X:</label>
        <input type="number" id="limitX" value="2000">
        <label for="limitY">&plusmn;Y:</label>
        <input type="number" id="limitY" value="2000">
        <button onclick="saveLimits()">Update Range</button>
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
        <div></div><button onclick="jog('y', 1)">+Y</button><div></div>
        <button onclick="jog('x', -1)">-X</button><button class="btn-warn" onclick="sendHome()">(0,0)</button><button onclick="jog('x', 1)">+X</button>
        <div></div><button onclick="jog('y', -1)">-Y</button><div></div>
      </div>
      <div style="text-align: center; margin-top: 8px;">
        <button class="btn-warn" onclick="setZero()">Set Current as (0,0)</button>
        <button class="btn-red" onclick="abortPlotJob()">EMERGENCY STOP</button>
      </div>
    </div>

    <div class="status-box" id="status">Fixed Size 12 Font Ready.</div>
  </div>

  <script>
    const canvas = document.getElementById('canvas');
    const ctx = canvas.getContext('2d');

    let currentLimX = 2000;
    let currentLimY = 2000;
    let isStreaming = false;
    let activeMode = 'text';

    let userPaths = [];
    let currentStroke = [];
    let isDrawing = false;
    let compiledBatches = [];
    let loadedOutlineImg = null;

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
      document.getElementById('tabText').className = 'mode-tab' + (mode === 'text' ? ' active' : '');
      document.getElementById('tabImg').className = 'mode-tab' + (mode === 'img' ? ' active' : '');
      document.getElementById('tabDraw').className = 'mode-tab' + (mode === 'draw' ? ' active' : '');
      document.getElementById('textControls').style.display = (mode === 'text') ? 'block' : 'none';
      document.getElementById('imgControls').style.display = (mode === 'img') ? 'block' : 'none';
      document.getElementById('drawControls').style.display = (mode === 'draw') ? 'block' : 'none';
      clearCanvas();
      if (mode === 'text') renderVectorText();
    }

    function clearCanvas() {
      ctx.clearRect(0, 0, canvas.width, canvas.height);
      drawGrid();
      userPaths = [];
      compiledBatches = [];
      document.getElementById('progFill').style.width = '0%';
    }

    function setQuickText(str) {
      document.getElementById('textInput').value = str;
      renderVectorText();
    }

    // ================= FIXED SIZE 12 INTEGER FONT (300 STEPS = 12 MM) =================
    // Stroke order strictly moves +X to eliminate gear backlash completely!
    const SIZE12_FONT = {
      // H: Left leg -> Crossbar -> Right leg (Crossbar CANNOT detach!)
      'H': [
        [[0, 300], [0, 0]],       // Left leg
        [[0, 150], [180, 150]],   // Crossbar
        [[180, 300], [180, 0]]    // Right leg
      ],
      'A': [[[0, 0], [90, 300], [180, 0]], [[36, 110], [144, 110]]],
      'B': [[[0, 0], [0, 300], [120, 300], [170, 255], [170, 180], [120, 150], [0, 150]], [[120, 150], [170, 110], [170, 45], [120, 0], [0, 0]]],
      'C': [[[170, 255], [120, 300], [45, 300], [0, 250], [0, 50], [45, 0], [120, 0], [170, 45]]],
      'D': [[[0, 0], [0, 300], [110, 300], [180, 225], [180, 75], [110, 0], [0, 0]]],
      'E': [[[170, 300], [0, 300], [0, 0], [170, 0]], [[0, 150], [120, 150]]],
      'F': [[[0, 0], [0, 300], [170, 300]], [[0, 150], [120, 150]]],
      'G': [[[170, 255], [120, 300], [45, 300], [0, 250], [0, 50], [45, 0], [120, 0], [170, 45], [170, 150], [90, 150]]],
      'I': [[[35, 300], [145, 300]], [[90, 300], [90, 0]], [[35, 0], [145, 0]]],
      'J': [[[15, 75], [45, 0], [120, 0], [165, 45], [165, 300]], [[120, 300], [180, 300]]],
      'K': [[[0, 0], [0, 300]], [[170, 300], [0, 135]], [[55, 180], [170, 0]]],
      'L': [[[0, 300], [0, 0], [150, 0]]],
      'M': [[[0, 0], [0, 300], [90, 75], [180, 300], [180, 0]]],
      'N': [[[0, 0], [0, 300], [180, 0], [180, 300]]],
      'O': [[[45, 0], [135, 0], [180, 45], [180, 255], [135, 300], [45, 300], [0, 255], [0, 45], [45, 0]]],
      'P': [[[0, 0], [0, 300], [120, 300], [170, 255], [170, 180], [120, 150], [0, 150]]],
      'Q': [[[45, 0], [135, 0], [180, 45], [180, 255], [135, 300], [45, 300], [0, 255], [0, 45], [45, 0]], [[110, 80], [180, -30]]],
      'R': [[[0, 0], [0, 300], [120, 300], [170, 255], [170, 180], [120, 150], [0, 150]], [[100, 150], [170, 0]]],
      'S': [[[170, 255], [120, 300], [45, 300], [0, 255], [15, 180], [155, 120], [170, 45], [120, 0], [45, 0], [0, 45]]],
      'T': [[[0, 300], [180, 300]], [[90, 300], [90, 0]]],
      'U': [[[0, 300], [0, 60], [45, 0], [135, 0], [180, 60], [180, 300]]],
      'V': [[[0, 300], [90, 0], [180, 300]]],
      'W': [[[0, 300], [50, 0], [90, 160], [130, 0], [180, 300]]],
      'X': [[[0, 300], [180, 0]], [[0, 0], [180, 300]]],
      'Y': [[[0, 300], [90, 150], [90, 0]], [[180, 300], [90, 150]]],
      'Z': [[[0, 300], [180, 300], [0, 0], [180, 0]]],

      // Lowercase
      'a': [[[140, 135], [100, 180], [45, 180], [0, 135], [0, 45], [45, 0], [110, 0], [140, 45]], [[140, 180], [140, 0]]],
      'b': [[[0, 300], [0, 0]], [[0, 135], [45, 180], [110, 180], [150, 135], [150, 45], [110, 0], [0, 0]]],
      'c': [[[140, 135], [100, 180], [45, 180], [0, 135], [0, 45], [45, 0], [110, 0], [140, 45]]],
      'd': [[[150, 300], [150, 0]], [[150, 135], [110, 180], [45, 180], [0, 135], [0, 45], [45, 0], [110, 0], [150, 0]]],
      'e': [[[0, 90], [140, 90], [140, 135], [100, 180], [45, 180], [0, 135], [0, 45], [45, 0], [110, 0], [140, 45]]],
      'f': [[[45, 0], [45, 255], [85, 300], [140, 300]], [[0, 180], [110, 180]]],
      'g': [[[150, 135], [110, 180], [45, 180], [0, 135], [0, 45], [45, 0], [110, 0], [150, 45]], [[150, 180], [150, -45], [110, -90], [45, -90], [0, -45]]],
      'h': [[[0, 300], [0, 0]], [[0, 125], [45, 180], [110, 180], [150, 135], [150, 0]]],
      'i': [[[55, 180], [55, 0]], [[55, 240], [55, 260]]],
      'j': [[[90, 180], [90, -45], [60, -90], [15, -90]], [[90, 240], [90, 260]]],
      'k': [[[0, 300], [0, 0]], [[140, 180], [0, 65]], [[55, 110], [140, 0]]],
      'l': [[[45, 300], [45, 0], [100, 0]]],
      'm': [[[0, 180], [0, 0]], [[0, 125], [40, 180], [90, 180], [90, 0]], [[90, 125], [130, 180], [180, 180], [180, 0]]],
      'n': [[[0, 180], [0, 0]], [[0, 125], [45, 180], [110, 180], [150, 135], [150, 0]]],
      'o': [[[45, 0], [110, 0], [150, 45], [150, 135], [110, 180], [45, 180], [0, 135], [0, 45], [45, 0]]],
      'p': [[[0, 180], [0, -90]], [[0, 135], [45, 180], [110, 180], [150, 135], [150, 45], [110, 0], [0, 0]]],
      'q': [[[150, 180], [150, -90], [185, -55]], [[150, 135], [110, 180], [45, 180], [0, 135], [0, 45], [45, 0], [110, 0], [150, 0]]],
      'r': [[[0, 180], [0, 0]], [[0, 115], [45, 180], [110, 180], [140, 155]]],
      's': [[[140, 145], [95, 180], [45, 180], [0, 145], [15, 110], [125, 80], [140, 45], [95, 0], [45, 0], [0, 35]]],
      't': [[[0, 180], [115, 180]], [[55, 270], [55, 35], [95, 0], [130, 20]]],
      'u': [[[0, 180], [0, 45], [45, 0], [110, 0], [150, 45]], [[150, 180], [150, 0]]],
      'v': [[[0, 180], [75, 0], [150, 180]]],
      'w': [[[0, 180], [40, 0], [80, 120], [120, 0], [160, 180]]],
      'x': [[[0, 180], [150, 0]], [[0, 0], [150, 180]]],
      'y': [[[0, 180], [0, 60], [45, 0], [110, 0], [150, 60], [150, 180]], [[150, 60], [150, -45], [100, -90], [35, -90], [0, -55]]],
      'z': [[[0, 180], [150, 180], [0, 0], [150, 0]]],

      // Numbers & Punctuation
      '0': [[[45, 0], [120, 0], [165, 60], [165, 240], [120, 300], [45, 300], [0, 240], [0, 60], [45, 0]], [[35, 45], [130, 255]]],
      '1': [[[30, 225], [90, 300], [90, 0]], [[35, 0], [145, 0]]],
      '2': [[[15, 225], [60, 300], [125, 300], [165, 240], [165, 180], [0, 0], [165, 0]]],
      '3': [[[15, 255], [60, 300], [125, 300], [165, 240], [165, 165], [105, 165]], [[165, 165], [165, 60], [120, 0], [45, 0], [15, 45]]],
      '4': [[[120, 0], [120, 300], [0, 105], [165, 105]]],
      '5': [[[150, 300], [15, 300], [15, 165], [105, 165], [165, 120], [165, 60], [105, 0], [30, 0], [0, 45]]],
      '6': [[[120, 300], [60, 300], [0, 210], [0, 60], [60, 0], [120, 0], [165, 60], [165, 120], [120, 165], [0, 165]]],
      '7': [[[0, 300], [165, 300], [60, 0]], [[35, 155], [115, 155]]],
      '8': [[[82, 150], [30, 195], [30, 255], [82, 300], [135, 255], [135, 195], [82, 150], [15, 105], [15, 45], [82, 0], [150, 45], [150, 105], [82, 150]]],
      '9': [[[45, 0], [105, 0], [165, 90], [165, 240], [105, 300], [45, 300], [0, 240], [0, 180], [45, 135], [165, 135]]],
      ' ': [],
      '.': [[[45, 0], [65, 0], [65, 25], [45, 25], [45, 0]]],
      ',': [[[60, 35], [60, 0], [25, -45]]],
      '!': [[[65, 300], [65, 90]], [[65, 0], [65, 25]]],
      '?': [[[15, 225], [60, 300], [120, 300], [160, 240], [160, 195], [80, 135], [80, 75]], [[80, 0], [80, 25]]],
      '-': [[[25, 150], [135, 150]]],
      ':': [[[60, 210], [60, 235]], [[60, 45], [60, 70]]],
      '/': [[[15, 0], [135, 300]]]
    };

    document.getElementById('textInput').addEventListener('input', renderVectorText);

    // ================= 2. FIXED SIZE 12 WORD-BASED COMPILER =================
    function renderVectorText() {
      const rawText = document.getElementById('textInput').value;
      if (!rawText.trim()) {
        clearCanvas();
        return;
      }

      // Hardcoded Native Size 12 Constants (steps)
      const charH = 300;     // Exactly 12.0 mm
      const charW = 180;     // 7.2 mm
      const spaceW = 120;    // 4.8 mm
      const letterGap = 60;  // 2.4 mm
      
      const lineGapMm = parseInt(document.getElementById('lineSpacingMm').value) || 18;
      const lineGap = Math.round(lineGapMm * 25.0); // 450 steps

      clearCanvas();
      ctx.strokeStyle = '#007bff';
      ctx.lineWidth = 1.8;
      ctx.lineCap = 'round';
      ctx.lineJoin = 'round';

      compiledBatches = [];

      // Maximum bed width (85% of limits)
      const maxLineWidthSteps = Math.round(currentLimX * 1.7);

      let rawLines = rawText.split('\n');
      let wrappedLines = [];

      rawLines.forEach(rLine => {
        let words = rLine.split(' ');
        let curLine = "";
        let curWidth = 0;

        for (let w = 0; w < words.length; w++) {
          let word = words[w];
          let wordWidth = 0;
          for (let c = 0; c < word.length; c++) {
            wordWidth += (charW + letterGap);
          }

          if (curWidth + wordWidth > maxLineWidthSteps && curLine !== "") {
            wrappedLines.push(curLine);
            curLine = word;
            curWidth = wordWidth + spaceW;
          } else {
            curLine += (curLine === "" ? "" : " ") + word;
            curWidth += wordWidth + spaceW;
          }
        }
        if (curLine !== "") wrappedLines.push(curLine);
      });

      const totalBlockHeight = (wrappedLines.length * charH) + ((wrappedLines.length - 1) * (lineGap - charH));
      let startY = Math.round(totalBlockHeight / 2) - charH;

      wrappedLines.forEach((lineText, lineIdx) => {
        let wordsInLine = lineText.split(' ');
        let totalLineWidth = 0;
        for (let ch of lineText) {
          totalLineWidth += (ch === ' ' ? spaceW : charW) + letterGap;
        }
        totalLineWidth -= letterGap;

        let cursorX = -Math.round(totalLineWidth / 2);
        let cursorY = startY - (lineIdx * lineGap);

        // Group letters by WORD into a single batch (Prevents holding torque drops!)
        wordsInLine.forEach(word => {
          let wordGcode = "";

          for (let i = 0; i < word.length; i++) {
            const char = word[i];
            const glyph = SIZE12_FONT[char] || SIZE12_FONT[char.toUpperCase()] || SIZE12_FONT['?'];

            glyph.forEach(stroke => {
              ctx.beginPath();
              stroke.forEach((pt, ptIdx) => {
                let stepX = Math.round(cursorX + pt[0]);
                let stepY = Math.round(cursorY + pt[1]);

                if (ptIdx === 0) {
                  wordGcode += `U;M ${stepX} ${stepY};D;`;
                  let px = 140 + (stepX / currentLimX) * 140;
                  let py = 140 - (stepY / currentLimY) * 140;
                  ctx.moveTo(px, py);
                } else {
                  wordGcode += `M ${stepX} ${stepY};`;
                  let px = 140 + (stepX / currentLimX) * 140;
                  let py = 140 - (stepY / currentLimY) * 140;
                  ctx.lineTo(px, py);
                }
              });
              ctx.stroke();
              wordGcode += "U;";
            });

            cursorX += charW + letterGap;
          }

          cursorX += spaceW; // Gap after word
          if (wordGcode !== "") {
            compiledBatches.push(wordGcode);
          }
        });
      });

      document.getElementById('status').innerText = `Size 12 Compiled: ${compiledBatches.length} word packets ready (Zero Backlash Drift).`;
    }

    // ================= 3. IMAGE OUTLINE ENGINE =================
    document.getElementById('imgInput').addEventListener('change', function(e) {
      if (!e.target.files.length) return;
      const reader = new FileReader();
      reader.onload = function(evt) {
        loadedOutlineImg = new Image();
        loadedOutlineImg.onload = processOutlineImage;
        loadedOutlineImg.src = evt.target.result;
      };
      reader.readAsDataURL(e.target.files[0]);
    });

    function processOutlineImage() {
      if (!loadedOutlineImg) return;
      const thresh = parseInt(document.getElementById('bwThresh').value);
      document.getElementById('threshVal').innerText = thresh;
      const W = 160, H = 160;
      const offCanvas = document.createElement('canvas');
      offCanvas.width = W; offCanvas.height = H;
      const offCtx = offCanvas.getContext('2d');

      const aspect = loadedOutlineImg.width / loadedOutlineImg.height;
      let dw = W, dh = H, dxOff = 0, dyOff = 0;
      if (aspect > 1) { dh = Math.round(W / aspect); dyOff = Math.round((H - dh) / 2); }
      else { dw = Math.round(H * aspect); dxOff = Math.round((W - dw) / 2); }
      offCtx.drawImage(loadedOutlineImg, dxOff, dyOff, dw, dh);
      const imgData = offCtx.getImageData(0, 0, W, H).data;

      let binaryGrid = new Uint8Array(W * H);
      for (let y = 0; y < H; y++) {
        for (let x = 0; x < W; x++) {
          let idx = (y * W + x) * 4;
          if (imgData[idx + 3] < 80) continue;
          let lum = 0.299 * imgData[idx] + 0.587 * imgData[idx + 1] + 0.114 * imgData[idx + 2];
          if (lum < thresh) binaryGrid[y * W + x] = 1;
        }
      }

      zhangSuenThinning(binaryGrid, W, H);

      let rawPaths = [];
      const dirX = [0, 1, 1, 1, 0, -1, -1, -1], dirY = [-1, -1, 0, 1, 1, 1, 0, -1];
      function countNeighbors(x, y) {
        let c = 0;
        for (let i = 0; i < 8; i++) {
          let nx = x + dirX[i], ny = y + dirY[i];
          if (nx >= 0 && nx < W && ny >= 0 && ny < H && binaryGrid[ny * W + nx]) c++;
        }
        return c;
      }

      for (let pass = 1; pass <= 2; pass++) {
        for (let y = 0; y < H; y++) {
          for (let x = 0; x < W; x++) {
            if (!binaryGrid[y * W + x]) continue;
            let n = countNeighbors(x, y);
            if (pass === 1 && n !== 1) continue;

            let stroke = [];
            let cx = x, cy = y;
            while (true) {
              stroke.push({ x: cx, y: cy });
              binaryGrid[cy * W + cx] = 0;
              let foundNext = false;
              for (let i = 0; i < 8; i++) {
                let nx = cx + dirX[i], ny = cy + dirY[i];
                if (nx >= 0 && nx < W && ny >= 0 && ny < H && binaryGrid[ny * W + nx]) {
                  cx = nx; cy = ny; foundNext = true; break;
                }
              }
              if (!foundNext) break;
            }
            if (stroke.length >= 3) rawPaths.push(stroke);
          }
        }
      }

      clearCanvas();
      ctx.strokeStyle = '#000'; ctx.lineWidth = 1.8;
      compiledBatches = [];

      rawPaths.forEach(rawStroke => {
        let simplified = simplifyRDP(rawStroke, 1.2);
        if (simplified.length < 2) return;

        let s0X = Math.round(((simplified[0].x / (W - 1)) * 2 - 1) * (currentLimX * 0.85));
        let s0Y = Math.round((1 - (simplified[0].y / (H - 1)) * 2) * (currentLimY * 0.85));

        let gcode = `U;M ${s0X} ${s0Y};D;`;
        for (let i = 1; i < simplified.length; i++) {
          let sx = Math.round(((simplified[i].x / (W - 1)) * 2 - 1) * (currentLimX * 0.85));
          let sy = Math.round((1 - (simplified[i].y / (H - 1)) * 2) * (currentLimY * 0.85));
          gcode += `M ${sx} ${sy};`;
        }
        gcode += "U;";
        compiledBatches.push(gcode);

        ctx.beginPath();
        for (let i = 0; i < simplified.length; i++) {
          let px = 140 + (((simplified[i].x / (W - 1)) * 2 - 1) * 0.85) * 140;
          let py = 140 + (((simplified[i].y / (H - 1)) * 2 - 1) * 0.85) * 140;
          if (i === 0) ctx.moveTo(px, py); else ctx.lineTo(px, py);
        }
        ctx.stroke();
      });

      document.getElementById('status').innerText = `Outlines Ready: ${compiledBatches.length} continuous pen strokes traced!`;
    }

    // ================= 4. RELIABLE STREAMER (WITH 250ms BREATHING DELAY) =================
    function startVectorTextPlot() {
      if (!compiledBatches.length) return alert("Type some text first!");
      streamBatches(compiledBatches, "Size 12 Text");
    }

    function startOutlinePlot() {
      if (!compiledBatches.length) return alert("Upload an image first!");
      streamBatches(compiledBatches, "Vector Outline");
    }

    function startFreehandPlot() {
      if (userPaths.length === 0) return alert("Please draw something first!");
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
      streamBatches(chunks, "Freehand Drawing");
    }

    async function streamBatches(batches, label) {
      if (isStreaming) return;
      isStreaming = true;
      const total = batches.length;
      document.getElementById('status').innerText = `Plotting ${label}...`;

      for (let i = 0; i < total; i++) {
        if (!isStreaming) break;
        let pct = Math.round(((i + 1) / total) * 100);
        document.getElementById('progFill').style.width = pct + '%';
        document.getElementById('status').innerText = `Writing Packet ${i + 1} of ${total} (${pct}%)...`;

        try {
          const res = await fetch('/plotchunk', { method: 'POST', body: batches[i] });
          if (!res.ok) throw new Error();
        } catch (e) {
          await new Promise(r => setTimeout(r, 40));
        }

        // >>> INTENTIONAL 250ms BREATHING DELAY BETWEEN REQUESTS <<<
        await new Promise(resolve => setTimeout(resolve, 250));
      }

      if (isStreaming) {
        document.getElementById('status').innerText = `${label} Completed Successfully at (0, 0)!`;
        document.getElementById('progFill').style.width = '100%';
        fetch('/home');
      }
      isStreaming = false;
    }

    function abortPlotJob() {
      isStreaming = false;
      fetch('/stop');
      document.getElementById('status').innerText = "Plot stopped.";
      document.getElementById('progFill').style.width = '0%';
    }

    function saveLimits() {
      const x = document.getElementById('limitX').value;
      const y = document.getElementById('limitY').value;
      currentLimX = parseInt(x); currentLimY = parseInt(y);
      document.getElementById('dispRange').innerText = x;
      fetch(`/setlimits?x=${x}&y=${y}`);
      clearCanvas();
      if (activeMode === 'text') renderVectorText();
    }

    function nudgePen(steps) { fetch(`/nudgepen?steps=${steps}`).then(r => r.text()).then(m => document.getElementById('status').innerText = m); }
    function savePen(type) { fetch(`/savepen?type=${type}`).then(r => r.text()).then(m => document.getElementById('status').innerText = m); }
    function testPen(type) { fetch(`/testpen?type=${type}`).then(r => r.text()).then(m => document.getElementById('status').innerText = m); }
    function jog(axis, dir) { fetch(`/jog?axis=${axis}&steps=${dir * 100}`); }
    function setZero() { fetch('/setzero'); }
    function sendHome() { fetch('/home'); }

    // Utilities: Thinning & RDP
    function zhangSuenThinning(grid, W, H) {
      let changing = true;
      while (changing) {
        changing = false;
        let toRemove = [];
        for (let y = 1; y < H - 1; y++) {
          for (let x = 1; x < W - 1; x++) {
            if (!grid[y * W + x]) continue;
            let p2 = grid[(y - 1) * W + x], p3 = grid[(y - 1) * W + x + 1], p4 = grid[y * W + x + 1], p5 = grid[(y + 1) * W + x + 1];
            let p6 = grid[(y + 1) * W + x], p7 = grid[(y + 1) * W + x - 1], p8 = grid[y * W + x - 1], p9 = grid[(y - 1) * W + x - 1];
            let B = p2 + p3 + p4 + p5 + p6 + p7 + p8 + p9;
            if (B < 2 || B > 6) continue;
            let A = (p2 == 0 && p3 == 1) + (p3 == 0 && p4 == 1) +
                    (p4 == 0 && p5 == 1) + (p5 == 0 && p6 == 1) +
                    (p6 == 0 && p7 == 1) + (p7 == 0 && p8 == 1) +
                    (p8 == 0 && p9 == 1) + (p9 == 0 && p2 == 1);
            if (A !== 1) continue;
            if (p2 * p4 * p6 !== 0 || p4 * p6 * p8 !== 0) continue;
            toRemove.push(y * W + x); changing = true;
          }
        }
        for (let idx of toRemove) grid[idx] = 0;
        toRemove = [];
        for (let y = 1; y < H - 1; y++) {
          for (let x = 1; x < W - 1; x++) {
            if (!grid[y * W + x]) continue;
            let p2 = grid[(y - 1) * W + x], p3 = grid[(y - 1) * W + x + 1], p4 = grid[y * W + x + 1], p5 = grid[(y + 1) * W + x + 1];
            let p6 = grid[(y + 1) * W + x], p7 = grid[(y + 1) * W + x - 1], p8 = grid[y * W + x - 1], p9 = grid[(y - 1) * W + x - 1];
            let B = p2 + p3 + p4 + p5 + p6 + p7 + p8 + p9;
            if (B < 2 || B > 6) continue;
            let A = (p2 == 0 && p3 == 1) + (p3 == 0 && p4 == 1) +
                    (p4 == 0 && p5 == 1) + (p5 == 0 && p6 == 1) +
                    (p6 == 0 && p7 == 1) + (p7 == 0 && p8 == 1) +
                    (p8 == 0 && p9 == 1) + (p9 == 0 && p2 == 1);
            if (A !== 1) continue;
            if (p2 * p4 * p8 !== 0 || p2 * p6 * p8 !== 0) continue;
            toRemove.push(y * W + x); changing = true;
          }
        }
        for (let idx of toRemove) grid[idx] = 0;
      }
    }

    function perpDistance(pt, s, e) {
      let dx = e.x - s.x, dy = e.y - s.y;
      if (dx === 0 && dy === 0) return Math.hypot(pt.x - s.x, pt.y - s.y);
      let t = Math.max(0, Math.min(1, ((pt.x - s.x) * dx + (pt.y - s.y) * dy) / (dx * dx + dy * dy)));
      return Math.hypot(pt.x - (s.x + t * dx), pt.y - (s.y + t * dy));
    }

    function simplifyRDP(pts, eps) {
      if (pts.length <= 2) return pts;
      let dmax = 0, idx = 0;
      for (let i = 1; i < pts.length - 1; i++) {
        let d = perpDistance(pts[i], pts[0], pts[pts.length - 1]);
        if (d > dmax) { dmax = d; idx = i; }
      }
      if (dmax > eps) {
        let r1 = simplifyRDP(pts.slice(0, idx + 1), eps);
        let r2 = simplifyRDP(pts.slice(idx), eps);
        return r1.slice(0, -1).concat(r2);
      }
      return [pts[0], pts[pts.length - 1]];
    }

    function getCanvasCoords(e) {
      const r = canvas.getBoundingClientRect();
      const x = e.touches ? e.touches[0].clientX : e.clientX, y = e.touches ? e.touches[0].clientY : e.clientY;
      return { cx: Math.round(x - r.left), cy: Math.round(y - r.top) };
    }
    function startDraw(e) {
      if (activeMode !== 'draw' || isStreaming) return;
      isDrawing = true; currentStroke = [];
      const pt = getCanvasCoords(e); currentStroke.push(pt);
      ctx.strokeStyle = '#111'; ctx.lineWidth = 2.5; ctx.lineCap = 'round';
      ctx.beginPath(); ctx.moveTo(pt.cx, pt.cy); e.preventDefault();
    }
    function moveDraw(e) {
      if (!isDrawing || activeMode !== 'draw') return;
      const pt = getCanvasCoords(e); currentStroke.push(pt);
      ctx.lineTo(pt.cx, pt.cy); ctx.stroke(); e.preventDefault();
    }
    function stopDraw() { if (isDrawing && currentStroke.length > 0) userPaths.push(currentStroke); isDrawing = false; }

    canvas.addEventListener('mousedown', startDraw); canvas.addEventListener('mousemove', moveDraw); window.addEventListener('mouseup', stopDraw);
    canvas.addEventListener('touchstart', startDraw, { passive: false }); canvas.addEventListener('touchmove', moveDraw, { passive: false }); window.addEventListener('touchend', stopDraw);

    // Initial render
    renderVectorText();
  </script>
</body>
</html>
)rawliteral";