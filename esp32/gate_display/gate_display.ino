/*
  Gate display: shows the gate's screen on the 2.0 inch TFT of the ESP32-S3 board.
  The laptop (tools\gate_test_one_camera.py with --display COMx) sends one line per change:

      MODE|DIRECTION|HINT|RESULT|OK

  Example:  RFID|IN|Tap the RFID card on the reader|OPEN 0000077727: entry allowed|1
  OK = 1 shows the result in green, 0 in red.

  Wiring (2.0 inch TFT on the ESP32-S3 expansion board, from the board's labels):
    BLK -> IO42   RES -> RST (board reset)   SDA -> IO40   CLK -> IO41
    CS  -> IO47   DC  -> IO39   VCC -> 3V3   GND -> GND

  Libraries (Arduino IDE > Tools > Manage Libraries): Adafruit GFX Library, Adafruit ST7789 Library.
  Board: "ESP32S3 Dev Module". Speed: 115200.
*/
#include <Adafruit_GFX.h>
#include <Adafruit_ST7789.h>

#define TFT_BLK  42
#define TFT_CS   47
#define TFT_DC   39
#define TFT_SDA  40   // MOSI
#define TFT_CLK  41   // SCLK

// Software SPI, and no separate reset pin: the board's RST resets the display too.
Adafruit_ST7789 tft(TFT_CS, TFT_DC, TFT_SDA, TFT_CLK, -1);

String mode = "CAMERA", direction = "IN", hint = "Ready", result = "", buffer = "";
bool ok = true;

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

  tft.setTextSize(2);
  tft.setTextColor(ST77XX_WHITE);
  tft.setCursor(8, 66);
  tft.print(hint);

  if (result.length() > 0) {
    tft.setTextSize(2);
    tft.setTextColor(ok ? ST77XX_GREEN : ST77XX_RED);
    tft.setCursor(8, 140);
    tft.print(result);
  }
}

void handleLine(String line) {
  line.trim();
  int p1 = line.indexOf('|');
  int p2 = line.indexOf('|', p1 + 1);
  int p3 = line.indexOf('|', p2 + 1);
  int p4 = line.indexOf('|', p3 + 1);
  if (p1 < 0 || p2 < 0 || p3 < 0 || p4 < 0) return;   // not a gate line
  mode = line.substring(0, p1);
  direction = line.substring(p1 + 1, p2);
  hint = line.substring(p2 + 1, p3);
  result = line.substring(p3 + 1, p4);
  ok = line.substring(p4 + 1) == "1";
  draw();
}

void setup() {
  Serial.begin(115200);
  pinMode(TFT_BLK, OUTPUT);
  digitalWrite(TFT_BLK, HIGH);       // backlight on
  tft.init(240, 320);
  tft.setRotation(1);                // landscape, 320 x 240
  draw();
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
