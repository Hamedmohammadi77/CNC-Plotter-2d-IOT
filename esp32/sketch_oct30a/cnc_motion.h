#pragma once
#include <Stepper.h>
#include <Preferences.h>

// --- Configuration & Constants ---
const int STEPS_PER_REV = 2048;

// Stepper instances (IN1, IN3, IN2, IN4) -- matches v2 HARDWARE_PROFILE_V1_BOARD (X:15..18, Y:8..11, Z:4..7)
Stepper motorX(STEPS_PER_REV, 15, 17, 16, 18);
Stepper motorY(STEPS_PER_REV, 8,  10, 9,  11);
Stepper motorZ(STEPS_PER_REV, 4,  6,  5,  7);

const int COIL_PINS[] = {15, 16, 17, 18, 8, 9, 10, 11, 4, 5, 6, 7};

// Machine State
long currentStepX = 0;
long currentStepY = 0;
long currentStepZ = 0;
long maxRangeX = 2000;
long maxRangeY = 2000;
int penUpPos = 0;
int penDownPos = 35;
bool isPenDown = false;
volatile bool abortPlot = false;

Preferences prefs;

// De-energize coils to prevent ULN2003 and motor overheating
void turnOffCoils() {
  for (int p : COIL_PINS) {
    pinMode(p, OUTPUT);
    digitalWrite(p, LOW);
  }
}

// Low-level Pen Z controls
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
    delay(85);
  }
  isPenDown = down;
  turnOffCoils();
}

// Clean Bresenham line stepping (No socket collisions)
void moveSimultaneousSteps(long targetX, long targetY) {
  targetX = constrain(targetX, -maxRangeX, maxRangeX);
  targetY = constrain(targetY, -maxRangeY, maxRangeY);

  long dx = abs(targetX - currentStepX);
  long dy = abs(targetY - currentStepY);
  long sx = (currentStepX < targetX) ? 1 : -1;
  long sy = (currentStepY < targetY) ? 1 : -1;
  long err = dx - dy;

  while (currentStepX != targetX || currentStepY != targetY) {
    yield(); // Keep background FreeRTOS & Watchdog happy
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

void moveAxisOnly(char axis, long target) {
  if (axis == 'x' || axis == 'X') {
    target = constrain(target, -maxRangeX, maxRangeX);
    motorX.step(target - currentStepX);
    currentStepX = target;
  } else if (axis == 'y' || axis == 'Y') {
    target = constrain(target, -maxRangeY, maxRangeY);
    motorY.step(target - currentStepY);
    currentStepY = target;
  }
  turnOffCoils();
}

// Sequential Homing (Eliminates power supply voltage sag)
void safeReturnHome() {
  setPen(false);
  delay(80);
  moveAxisOnly('x', 0);
  delay(60);
  moveAxisOnly('y', 0);
  turnOffCoils();
}

// Execute individual stroke chunk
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

void initMotionSystem() {
  prefs.begin("cnc", true);
  penUpPos = prefs.getInt("penUp", 0);
  penDownPos = prefs.getInt("penDown", 35);
  maxRangeX = prefs.getLong("limX", 2000);
  maxRangeY = prefs.getLong("limY", 2000);
  prefs.end();

  currentStepZ = penUpPos;
  motorX.setSpeed(14);
  motorY.setSpeed(14);
  motorZ.setSpeed(14);
  turnOffCoils();
}