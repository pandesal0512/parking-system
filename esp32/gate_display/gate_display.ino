/*
  Gate display (ESP32-S3). Receives one line per gate change from the laptop over USB:

      MODE|DIRECTION|HINT|RESULT|OK

  Example:  RFID|IN|Tap the RFID card on the reader|OPEN 0000077727: entry allowed|1

  Without a screen (USE_TFT 0) every received line is printed to the Serial Monitor, so you can
  see that the laptop's data arrives. Speed: 115200.

  With the 2.0 inch TFT wired (set USE_TFT to 1, and install Adafruit GFX + Adafruit ST7789),
  the same lines are drawn on the screen. Wiring: BLK -> IO42, RES -> RST, SDA -> IO40, CLK -> IO41,
  CS -> IO47, DC -> IO39, VCC -> 3V3, GND -> GND.
*/
#define USE_TFT 0

#if USE_TFT
#include <Adafruit_GFX.h>
#include <Adafruit_ST7789.h>
#define TFT_BLK 42
#define TFT_CS  47
#define TFT_DC  39
#define TFT_SDA 40
#define TFT_CLK 41
Adafruit_ST7789 tft(TFT_CS, TFT_DC, TFT_SDA, TFT_CLK, -1);
#endif

String mode = "CAMERA", direction = "IN", hint = "Ready", result = "", buffer = "";
bool ok = true;
unsigned long received = 0;

#if USE_TFT
void draw() {
  tft.fillScreen(ST77XX_BLACK);
  tft.setTextWrap(true);
  tft.setTextSize(2);
  tft.setTextColor(ST77XX_CYAN);
  tft.setCursor(8, 6);
  tft.print("MODE: " + mode);
  tft.setCursor(8, 30);
  tft.print("DIRECTION: " + direction);
  tft.drawFastHLine(0, 56, 320, ST77XX_WHITE);
  tft.setTextColor(ST77XX_WHITE);
  tft.setCursor(8, 66);
  tft.print(hint);
  if (result.length() > 0) {
    tft.setTextColor(ok ? ST77XX_GREEN : ST77XX_RED);
    tft.setCursor(8, 140);
    tft.print(result);
  }
}
#endif

void handleLine(String line) {
  line.trim();
  int p1 = line.indexOf('|');
  int p2 = line.indexOf('|', p1 + 1);
  int p3 = line.indexOf('|', p2 + 1);
  int p4 = line.indexOf('|', p3 + 1);
  if (p1 < 0 || p2 < 0 || p3 < 0 || p4 < 0) {
    Serial.println("Not a gate line, ignored: " + line);
    return;
  }
  mode = line.substring(0, p1);
  direction = line.substring(p1 + 1, p2);
  hint = line.substring(p2 + 1, p3);
  result = line.substring(p3 + 1, p4);
  ok = line.substring(p4 + 1) == "1";
  received++;

  Serial.println();
  Serial.print("Line " + String(received) + " received: ");
  Serial.println(ok ? "ALLOWED" : "REFUSED");
  Serial.println("  mode:      " + mode);
  Serial.println("  direction: " + direction);
  Serial.println("  hint:      " + hint);
  Serial.println("  result:    " + result);

#if USE_TFT
  draw();
#endif
}

void setup() {
  Serial.begin(115200);
  delay(500);
#if USE_TFT
  pinMode(TFT_BLK, OUTPUT);
  digitalWrite(TFT_BLK, HIGH);
  tft.init(240, 320);
  tft.setRotation(1);
  draw();
#endif
  Serial.println();
  Serial.println("Gate display ready. Waiting for lines from the laptop...");
}

void loop() {
  while (Serial.available()) {
    char c = Serial.read();
    if (c == '\n') {
      handleLine(buffer);
      buffer = "";
    } else if (c != '\r') {
      buffer += c;
      if (buffer.length() > 200) buffer = "";   // guard against a garbled line
    }
  }
}
