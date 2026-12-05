/*
  Gate board: ESP32-S3 with a camera and an RFID reader. One board per lane (IN and OUT), same sketch.

  What it does
    1. A driver taps an RFID tag on the reader (or, if you wired one, a vehicle sensor sees a vehicle).
    2. The board takes a picture of the plate and sends it, with the tag number, over Wi-Fi to the
       laptop's reader service (python tools/plate_gate.py). The laptop reads the plate from the picture
       and asks the backend. The backend checks that the plate AND the tag belong to the same approved
       vehicle with a valid reservation, and decides.
    3. The laptop answers {"allowed":true/false,"message":"..."} and the board acts:
         allowed  -> green LED, short beep, the barrier (servo) lifts for a few seconds (IN board only)
         refused  -> red LED, long beep, the barrier stays closed
         no answer-> red LED, the barrier stays closed (use the manual gate)
    The board decides nothing itself. It also sends a heartbeat every 10 seconds (the Gate page shows it Online).

  Every tag that is tapped is printed on the Serial Monitor (115200 baud) as  TAG 04A3B2C1 . Use that text
  when the super admin assigns the tag to a vehicle in the web app.

  A small web page on this board shows what the camera sees, to aim it:  http://<board address>/capture
  (add ?token=<READER_TOKEN> when READER_TOKEN is set).

  Arduino IDE (only the tool used to flash the board):
    Board "ESP32S3 Dev Module" (or your board's name), PSRAM "OPI PSRAM" (or as your board says),
    Partition scheme "Huge APP" if the sketch does not fit.
    Libraries (Sketch > Include Library > Manage Libraries): ArduinoJson (version 7), ESP32Servo, MFRC522 (by GithubCommunity, 1.4.x).
    The camera library (esp_camera) comes with the ESP32 board package (version 3.x).
  Not tested on real hardware: check every pin number below against your wiring and your board's pin map first.
*/
#include <WiFi.h>
#include <WebServer.h>
#include <HTTPClient.h>
#include <SPI.h>
#include <ArduinoJson.h>
#include <ESP32Servo.h>
#include <MFRC522.h>
#include "esp_camera.h"

// =============================== CHANGE THESE ===============================

// ---- which lane is this board? ----
const char* DIRECTION  = "IN";                  // "IN" on the entrance board, "OUT" on the exit board
const char* DEVICE_ID  = "gate-entry";          // "gate-entry" / "gate-exit": the name the Gate page shows
const bool  HAS_BARRIER = (strcmp(DIRECTION, "IN") == 0);   // only the entrance board moves the barrier. Set true/false by hand to change.

// ---- Wi-Fi and the gate laptop ----
const char* WIFI_SSID    = "YOUR_WIFI";
const char* WIFI_PASS    = "YOUR_WIFI_PASSWORD";
const char* LAPTOP_HOST  = "192.168.1.20";      // the laptop running tools/plate_gate.py (NOT localhost)
const int   LAPTOP_PORT  = 8090;                // the --port of plate_gate.py
const char* READER_TOKEN = "";                  // same as the READER_TOKEN of plate_gate.py ("" = not used)

// ---- RFID reader (MFRC522, SPI). Placeholders: pick free pins on YOUR board ----
const int RFID_SCK  = 14;
const int RFID_MISO = 21;
const int RFID_MOSI = 47;
const int RFID_SS   = 41;     // SDA / SS on the reader
const int RFID_RST  = 42;

// ---- barrier, lights, buzzer, vehicle sensor (-1 = not connected) ----
const int SERVO_PIN = 1;      // barrier servo signal (power it from 5V, share GND with the board)
const int LED_GREEN = 38;
const int LED_RED   = 39;
const int BUZZER    = 40;     // active buzzer
const int IR_PIN    = -1;     // optional vehicle sensor: LOW when a vehicle is in front of it
const int BARRIER_CLOSED_ANGLE = 0;
const int BARRIER_OPEN_ANGLE   = 90;
const unsigned long BARRIER_OPEN_MS = 5000;
const unsigned long SAME_TAG_PAUSE_MS = 4000;   // the same tag is ignored for this long after a read
const unsigned long SENSOR_PAUSE_MS   = 6000;   // after a sensor trigger, wait this long before the next one

// ---- camera pins: the commonly published map for the Freenove ESP32-S3-WROOM CAM. VERIFY against your board's pin table ----
#define CAM_PIN_PWDN   -1
#define CAM_PIN_RESET  -1
#define CAM_PIN_XCLK   15
#define CAM_PIN_SIOD    4
#define CAM_PIN_SIOC    5
#define CAM_PIN_D7     16   // Y9
#define CAM_PIN_D6     17   // Y8
#define CAM_PIN_D5     18   // Y7
#define CAM_PIN_D4     12   // Y6
#define CAM_PIN_D3     10   // Y5
#define CAM_PIN_D2      8   // Y4
#define CAM_PIN_D1      9   // Y3
#define CAM_PIN_D0     11   // Y2
#define CAM_PIN_VSYNC   6
#define CAM_PIN_HREF    7
#define CAM_PIN_PCLK   13
// Picture size: bigger reads small plates better but is slower to send. FRAMESIZE_SVGA = 800x600, FRAMESIZE_XGA = 1024x768.
const framesize_t FRAME_SIZE = FRAMESIZE_XGA;

// ============================================================================

Servo barrier;
MFRC522 rfid(RFID_SS, RFID_RST);
WebServer web(80);

unsigned long lastBeat = 0;
unsigned long lastWifiTry = 0;
unsigned long lastTagAt = 0;
unsigned long lastSensorAt = 0;
String lastTag = "";
bool cameraReady = false;
bool sensorWasClear = true;

String laptopUrl(const char* path) {
  return String("http://") + LAPTOP_HOST + ":" + LAPTOP_PORT + path;
}

void beep(int ms) {
  if (BUZZER < 0) return;
  digitalWrite(BUZZER, HIGH);
  delay(ms);
  digitalWrite(BUZZER, LOW);
}

void lights(bool green, bool red) {
  digitalWrite(LED_GREEN, green ? HIGH : LOW);
  digitalWrite(LED_RED, red ? HIGH : LOW);
}

bool startCamera() {
  camera_config_t config = {};
  config.ledc_channel = LEDC_CHANNEL_0;
  config.ledc_timer = LEDC_TIMER_0;
  config.pin_d0 = CAM_PIN_D0;
  config.pin_d1 = CAM_PIN_D1;
  config.pin_d2 = CAM_PIN_D2;
  config.pin_d3 = CAM_PIN_D3;
  config.pin_d4 = CAM_PIN_D4;
  config.pin_d5 = CAM_PIN_D5;
  config.pin_d6 = CAM_PIN_D6;
  config.pin_d7 = CAM_PIN_D7;
  config.pin_xclk = CAM_PIN_XCLK;
  config.pin_pclk = CAM_PIN_PCLK;
  config.pin_vsync = CAM_PIN_VSYNC;
  config.pin_href = CAM_PIN_HREF;
  config.pin_sccb_sda = CAM_PIN_SIOD;
  config.pin_sccb_scl = CAM_PIN_SIOC;
  config.pin_pwdn = CAM_PIN_PWDN;
  config.pin_reset = CAM_PIN_RESET;
  config.xclk_freq_hz = 20000000;
  config.pixel_format = PIXFORMAT_JPEG;
  config.frame_size = FRAME_SIZE;
  config.jpeg_quality = 12;                  // 0 to 63, lower = better picture and bigger file
  config.grab_mode = CAMERA_GRAB_LATEST;
  if (psramFound()) {
    config.fb_location = CAMERA_FB_IN_PSRAM;
    config.fb_count = 2;
  } else {
    config.fb_location = CAMERA_FB_IN_DRAM;
    config.fb_count = 1;
    config.frame_size = FRAMESIZE_SVGA;      // without PSRAM the picture must be small
  }
  return esp_camera_init(&config) == ESP_OK;
}

// A fresh picture. The first one taken after a wait can be old, so it is thrown away.
camera_fb_t* takePicture() {
  if (!cameraReady) return nullptr;
  camera_fb_t* old = esp_camera_fb_get();
  if (old) esp_camera_fb_return(old);
  return esp_camera_fb_get();
}

// The page that shows what the camera sees (to aim it).
void handleCapture() {
  if (strlen(READER_TOKEN) > 0 && web.arg("token") != READER_TOKEN) {
    web.send(401, "text/plain", "Wrong token");
    return;
  }
  camera_fb_t* fb = takePicture();
  if (!fb) {
    web.send(503, "text/plain", "Camera not ready");
    return;
  }
  web.sendHeader("Cache-Control", "no-store");
  web.setContentLength(fb->len);
  web.send(200, "image/jpeg", "");
  web.client().write(fb->buf, fb->len);
  esp_camera_fb_return(fb);
}

// Sends the picture and the tag to the laptop. Returns true when the laptop answered.
bool askLaptop(const String& tag, bool& allowed, String& message) {
  if (WiFi.status() != WL_CONNECTED) return false;
  camera_fb_t* fb = takePicture();
  if (!fb) { message = "Camera error"; return false; }

  HTTPClient http;
  http.setTimeout(20000);                    // the first plate read after start-up can be slow
  http.begin(laptopUrl("/read"));
  http.addHeader("Content-Type", "image/jpeg");
  http.addHeader("X-Direction", DIRECTION);
  http.addHeader("X-Device-Id", DEVICE_ID);
  http.addHeader("X-Rfid", tag);
  if (strlen(READER_TOKEN) > 0) http.addHeader("X-Reader-Token", READER_TOKEN);
  int code = http.POST(fb->buf, fb->len);
  esp_camera_fb_return(fb);

  if (code != 200 && code != 400 && code != 401) { http.end(); return false; }
  JsonDocument answer;
  DeserializationError err = deserializeJson(answer, http.getString());
  http.end();
  if (err) return false;
  allowed = answer["allowed"] | false;
  message = String((const char*)(answer["message"] | ""));
  return true;
}

void heartbeat() {
  if (WiFi.status() != WL_CONNECTED) return;
  HTTPClient http;
  http.setTimeout(3000);
  http.begin(laptopUrl("/heartbeat"));
  http.addHeader("X-Device-Id", DEVICE_ID);
  if (strlen(READER_TOKEN) > 0) http.addHeader("X-Reader-Token", READER_TOKEN);
  http.POST("");
  http.end();
}

void openBarrier() {
  if (!HAS_BARRIER || SERVO_PIN < 0) return;
  barrier.write(BARRIER_OPEN_ANGLE);
  delay(BARRIER_OPEN_MS);
  barrier.write(BARRIER_CLOSED_ANGLE);
}

// One vehicle at the gate. `tag` is "" when the sensor (not a tag) started it.
void processVehicle(const String& tag) {
  lights(true, true);                        // both on = reading
  bool allowed = false;
  String message;
  if (!askLaptop(tag, allowed, message)) {
    allowed = false;
    if (message.length() == 0) message = "Use the manual gate";
  }
  Serial.println(String(allowed ? "ALLOWED: " : "REFUSED: ") + message);

  lights(allowed, !allowed);
  if (allowed) {
    beep(150);
    openBarrier();
  } else {
    beep(600);
    delay(1500);
  }
  lights(false, false);
}

// Returns the tag number as capital hex ("04A3B2C1"), or "" when no tag is on the reader.
String readTag() {
  if (!rfid.PICC_IsNewCardPresent() || !rfid.PICC_ReadCardSerial()) return "";
  String tag = "";
  for (byte i = 0; i < rfid.uid.size; i++) {
    if (rfid.uid.uidByte[i] < 0x10) tag += "0";
    tag += String(rfid.uid.uidByte[i], HEX);
  }
  tag.toUpperCase();
  rfid.PICC_HaltA();
  rfid.PCD_StopCrypto1();
  return tag;
}

void setup() {
  Serial.begin(115200);
  pinMode(LED_GREEN, OUTPUT);
  pinMode(LED_RED, OUTPUT);
  if (BUZZER >= 0) pinMode(BUZZER, OUTPUT);
  if (IR_PIN >= 0) pinMode(IR_PIN, INPUT_PULLUP);
  lights(false, true);                       // red = not ready yet

  if (HAS_BARRIER && SERVO_PIN >= 0) {
    barrier.attach(SERVO_PIN);
    barrier.write(BARRIER_CLOSED_ANGLE);
  }

  SPI.begin(RFID_SCK, RFID_MISO, RFID_MOSI, RFID_SS);
  rfid.PCD_Init();

  cameraReady = startCamera();
  Serial.println(cameraReady ? "Camera ready." : "CAMERA FAILED: check the camera pins and PSRAM setting.");

  WiFi.mode(WIFI_STA);
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  unsigned long started = millis();
  while (WiFi.status() != WL_CONNECTED && millis() - started < 20000) delay(300);
  if (WiFi.status() == WL_CONNECTED) {
    Serial.println(String("Wi-Fi connected. Board address: ") + WiFi.localIP().toString());
  } else {
    Serial.println("Wi-Fi NOT connected. Check WIFI_SSID and WIFI_PASS.");
  }

  web.on("/capture", handleCapture);
  web.begin();

  Serial.println(String("Gate board ") + DEVICE_ID + " (" + DIRECTION + ") ready. Tap a tag: its number is printed as TAG <number>.");
  lights(false, !(cameraReady && WiFi.status() == WL_CONNECTED));
}

void loop() {
  if (WiFi.status() != WL_CONNECTED && millis() - lastWifiTry > 5000) {
    lastWifiTry = millis();
    WiFi.reconnect();
  }
  web.handleClient();
  if (millis() - lastBeat > 10000) { heartbeat(); lastBeat = millis(); }

  String tag = readTag();
  if (tag.length() > 0) {
    Serial.println("TAG " + tag);
    if (tag != lastTag || millis() - lastTagAt > SAME_TAG_PAUSE_MS) {   // the same tag held on the reader is read once
      lastTag = tag;
      processVehicle(tag);
    }
    lastTagAt = millis();                    // measured from the last time the tag was seen
  }

  if (IR_PIN >= 0) {
    bool clear = digitalRead(IR_PIN) == HIGH;
    if (!clear && sensorWasClear && millis() - lastSensorAt > SENSOR_PAUSE_MS) {
      lastSensorAt = millis();
      processVehicle("");                    // a vehicle without a tap: the plate alone is sent
    }
    sensorWasClear = clear;
  }
}
