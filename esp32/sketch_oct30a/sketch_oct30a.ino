#include <WiFi.h>
#include <WebServer.h>
#include "cnc_motion.h"
#include "webpage.h"

const char* ssid = "ESP32-CNC-Plotter";
const char* password = "Plotter2026";

WebServer server(80);

// ================= HTTP HANDLERS =================

void handleStatus() {
  String json = "{\"x\":" + String(currentStepX) + ",\"y\":" + String(currentStepY) + ",\"z\":" + String(currentStepZ) + ",\"pen\":" + (isPenDown ? "true" : "false") + ",\"penUp\":" + String(penUpPos) + ",\"penDown\":" + String(penDownPos) + ",\"limX\":" + String(maxRangeX) + ",\"limY\":" + String(maxRangeY) + "}";
  server.send(200, "application/json", json);
}

void handlePlotChunk() {
  if (server.hasArg("plain")) {
    executeChunk(server.arg("plain"));
  }
  server.send(200, "text/plain", "ACK");
}

void handleJog() {
  if (server.hasArg("axis") && server.hasArg("steps")) {
    char axis = server.arg("axis").charAt(0);
    long steps = server.arg("steps").toInt();
    if (axis == 'x' || axis == 'X') moveAxisOnly('x', currentStepX + steps);
    else if (axis == 'y' || axis == 'Y') moveAxisOnly('y', currentStepY + steps);
  }
  server.send(200, "text/plain", "OK");
}

void handleSetLimits() {
  if (server.hasArg("x") && server.hasArg("y")) {
    maxRangeX = abs(server.arg("x").toInt());
    maxRangeY = abs(server.arg("y").toInt());
    prefs.begin("cnc", false);
    prefs.putLong("limX", maxRangeX);
    prefs.putLong("limY", maxRangeY);
    prefs.end();
  }
  server.send(200, "text/plain", "OK");
}

void handleNudgePen() {
  if (server.hasArg("steps")) {
    movePenRawSteps(server.arg("steps").toInt());
    server.send(200, "text/plain", "Nudged (Z: " + String(currentStepZ) + ")");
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
    } else {
      penDownPos = currentStepZ;
      prefs.putInt("penDown", penDownPos);
    }
    prefs.end();
    server.send(200, "text/plain", "Saved " + type);
    return;
  }
  server.send(400, "text/plain", "Missing type");
}

// ================= SETUP & LOOP =================

void setup() {
  Serial.begin(115200);
  initMotionSystem();

  WiFi.softAP(ssid, password);
  Serial.println("\n--- ESP32 Solid Modular CNC Online ---");
  Serial.print("Open in Browser: http://");
  Serial.println(WiFi.softAPIP());

  server.on("/testpen", HTTP_GET, []() {
    if (server.hasArg("type")) {
      String t = server.arg("type");
      setPen(t == "down");
      server.send(200, "text/plain", "Pen moved to " + t);
      return;
    }
    server.send(400, "text/plain", "Missing type");
  });

  // Web routes
  server.on("/", HTTP_GET, []() {
    server.send_P(200, "text/html", HTML_PAGE);
  });
  server.on("/status", HTTP_GET, handleStatus);
  server.on("/plotchunk", HTTP_POST, handlePlotChunk);
  server.on("/jog", HTTP_GET, handleJog);
  server.on("/setlimits", HTTP_GET, handleSetLimits);
  server.on("/nudgepen", HTTP_GET, handleNudgePen);
  server.on("/savepen", HTTP_GET, handleSavePen);
  server.on("/home", HTTP_GET, []() {
    safeReturnHome();
    server.send(200, "text/plain", "Homed");
  });
  server.on("/setzero", HTTP_GET, []() {
    currentStepX = currentStepY = 0;
    currentStepZ = penUpPos;
    turnOffCoils();
    server.send(200, "text/plain", "Zeroed");
  });
  server.on("/stop", HTTP_GET, []() {
    abortPlot = true;
    setPen(false);
    turnOffCoils();
    server.send(200, "text/plain", "Stopped");
  });

  server.begin();
}

void loop() {
  server.handleClient();
}