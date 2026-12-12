/*
  Gate display over Wi-Fi (ESP32-S3 + 2.0 inch 240x320 TFT, ST7789).

  The gate computer (tools/gate_desk.py --display-url http://<this board's address>) sends one small JSON message
  after every gate change:   POST /show   with the header  X-Device-Key: <DEVICE_KEY>
      {"mode":"CAMERA","direction":"IN","hint":"Point the plate at the camera","result":"OPEN ABC 1234: Welcome","ok":true}
  The board draws it. Green = the gate opens, red = keep closed.

  The board decides nothing. If it is off, the gate still works and the computer screen still shows the answer.
  Every 10 seconds it tells the backend it is alive, so the Gate tab in the web app shows it Online or Offline.

  Setup
    1. Fill in the four lines under "CHANGE THESE" (Wi-Fi name and password of YOUR OWN router, the backend address, the key).
    2. Arduino IDE: board "ESP32S3 Dev Module". Libraries: Adafruit GFX, Adafruit ST7789, ArduinoJson (version 7).
    3. Flash it. The screen and the Serial Monitor (115200) show the board's address, for example 192.168.0.160.
    4. In the router, give this board a fixed address (DHCP reservation, "same IP"), then put that address in
       deploy\run-gate.bat as DISPLAY_URL.
    5. No board yet? Test the gate desk with  python tools\fake_display.py  (see docs/HARDWARE.md).

  Wiring (same as gate_display.ino): BLK -> IO42, RES -> RST, SDA -> IO40, CLK -> IO41, CS -> IO47, DC -> IO39, VCC -> 3V3, GND -> GND.
  NOT TESTED ON REAL HARDWARE: it was written without the board. Check the wiring and the screen driver (ST7789) first.
*/
#include <WiFi.h>
#include <WebServer.h>
#include <HTTPClient.h>
#include <ArduinoJson.h>
#include <Adafruit_GFX.h>
#include <Adafruit_ST7789.h>

// =============================== CHANGE THESE ===============================
const char* WIFI_SSID   = "YOUR_ROUTER_WIFI";
const char* WIFI_PASS   = "YOUR_ROUTER_PASSWORD";
const char* BACKEND_URL = "http://192.168.0.151:8080";   // the backend computer (NOT localhost)
const char* DEVICE_KEY  = "GateKey2026Mabini";           // the same as DEVICE_API_KEY on the server and the gate computer
const char* DEVICE_ID   = "gate-screen";                 // the name the Gate tab shows
// ============================================================================

#define TFT_BLK 42
#define TFT_CS  47
#define TFT_DC  39
#define TFT_SDA 40
#define TFT_CLK 41
Adafruit_ST7789 tft(TFT_CS, TFT_DC, TFT_SDA, TFT_CLK, -1);
WebServer web(80);

String mode = "CAMERA", direction = "IN", hint = "Waiting for the gate...", result = "";
bool ok = true;
unsigned long lastBeat = 0, lastWifiTry = 0;

void drawStatus(const String& line1, const String& line2) {
  tft.fillScreen(ST77XX_BLACK);
  tft.setTextWrap(true);
  tft.setTextSize(2);
  tft.setTextColor(ST77XX_CYAN);
  tft.setCursor(8, 8);   tft.print(line1);
  tft.setTextColor(ST77XX_WHITE);
  tft.setCursor(8, 40);  tft.print(line2);
}

void draw() {
  tft.fillScreen(ST77XX_BLACK);
  tft.setTextWrap(true);
  tft.setTextSize(2);
  tft.setTextColor(ST77XX_CYAN);
  tft.setCursor(8, 6);   tft.print("MODE: " + mode);
  tft.setCursor(8, 30);  tft.print("LANE: " + direction);
  tft.drawFastHLine(0, 56, 320, ST77XX_WHITE);
  tft.setTextColor(ST77XX_WHITE);
  tft.setCursor(8, 66);  tft.print(hint);
  if (result.length() > 0) {
    tft.setTextColor(ok ? ST77XX_GREEN : ST77XX_RED);
    tft.setCursor(8, 140);
    tft.print(result);
  }
}

// POST /show
void handleShow() {
  if (web.header("X-Device-Key") != DEVICE_KEY) {
    web.send(401, "text/plain", "wrong key");
    return;
  }
  JsonDocument doc;
  if (deserializeJson(doc, web.arg("plain")) || !doc["mode"].is<const char*>() || !doc["direction"].is<const char*>() ||
      !doc["hint"].is<const char*>() || !doc["result"].is<const char*>()) {
    web.send(400, "text/plain", "bad message");
    return;
  }
  mode = String((const char*)doc["mode"]).substring(0, 10);
  direction = String((const char*)doc["direction"]).substring(0, 10);
  hint = String((const char*)doc["hint"]).substring(0, 60);
  result = String((const char*)doc["result"]).substring(0, 60);
  ok = doc["ok"] | false;
  web.send(200, "text/plain", "ok");
  Serial.println(String(ok ? "OK  " : "NO  ") + mode + " " + direction + " | " + hint + " | " + result);
  draw();
}

// GET /  : a quick check from a browser that the board is alive
void handleRoot() {
  web.send(200, "text/plain", String(DEVICE_ID) + " is running. Last: " + mode + " " + direction + " | " + result);
}

void heartbeat() {
  if (WiFi.status() != WL_CONNECTED) return;
  HTTPClient http;
  http.setTimeout(2000);
  http.begin(String(BACKEND_URL) + "/api/device/heartbeat");
  http.addHeader("Content-Type", "application/json");
  http.addHeader("X-Device-Key", DEVICE_KEY);
  http.POST(String("{\"deviceId\":\"") + DEVICE_ID + "\"}");
  http.end();
}

void setup() {
  Serial.begin(115200);
  pinMode(TFT_BLK, OUTPUT);
  digitalWrite(TFT_BLK, HIGH);
  tft.init(240, 320);
  tft.setRotation(1);
  drawStatus("Gate display", "Connecting to Wi-Fi...");

  WiFi.mode(WIFI_STA);
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  unsigned long started = millis();
  while (WiFi.status() != WL_CONNECTED && millis() - started < 20000) delay(300);
  if (WiFi.status() == WL_CONNECTED) {
    String address = WiFi.localIP().toString();
    Serial.println("Wi-Fi connected. Board address: " + address);
    drawStatus("Gate display", "Address:\n" + address);
    delay(4000);                       // long enough to read the address for run-gate.bat
  } else {
    Serial.println("Wi-Fi NOT connected. Check WIFI_SSID and WIFI_PASS.");
    drawStatus("Wi-Fi failed", "Check the router name and password.");
  }

  const char* wanted[] = {"X-Device-Key"};
  web.collectHeaders(wanted, 1);
  web.on("/", HTTP_GET, handleRoot);
  web.on("/show", HTTP_POST, handleShow);
  web.begin();
  if (WiFi.status() == WL_CONNECTED) draw();
}

void loop() {
  if (WiFi.status() != WL_CONNECTED && millis() - lastWifiTry > 5000) {
    lastWifiTry = millis();
    WiFi.reconnect();
  }
  web.handleClient();
  if (millis() - lastBeat > 10000) { heartbeat(); lastBeat = millis(); }
}
