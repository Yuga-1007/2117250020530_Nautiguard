/*
 * NAUTIGUARD - Module 2: Environmental Hazard Detection
 * Phase 3 - Sensors + local alarm + Wi-Fi link to the Java server
 *
 * Board     : NodeMCU-32 / ESP32 Dev Module (38-pin)
 * Libraries : "DHT sensor library" by Adafruit (+ "Adafruit Unified Sensor")
 * Serial    : 115200 baud
 * Settings  : Wi-Fi name/password in secrets.h
 *
 * Every 2 s the ESP32 reads the sensors, drives the LED/buzzer locally, and
 * POSTs a JSON reading to  http://<laptop>:5050/api/readings .
 * The laptop is found automatically: the ESP32 broadcasts "NAUTIGUARD_DISCOVER"
 * on UDP port 5051 and the Java server answers "NAUTIGUARD_SERVER <port>".
 *
 * Networking runs in its own FreeRTOS task, so a slow or missing server never
 * delays the local alarm.
 *
 * Wiring (labels printed on the board):
 *   MQ-2 AO    -> 10k -> P34 -> 20k -> GND   (divider REQUIRED; MQ-2 VCC=5V, GND=GND)
 *   DHT11 DATA -> P4    (VCC=3V3)
 *   Flame DO   -> P27   (optional, VCC=3V3)
 *   Red LED    -> P25 -> 220R -> LED -> GND
 *   Buzzer     -> P26 (via NPN transistor for a 6-12 V buzzer)
 *
 * Serial commands: h help | s thresholds | c recalibrate MQ-2 | 0-3 force status | x stop | n network info
 * Educational prototype - not a certified safety device.
 */

#include <WiFi.h>
#include <WiFiUdp.h>
#include <HTTPClient.h>
#include <DHT.h>
#include "secrets.h"

// ---------------- Identity / network ----------------
const char* DEVICE_ID = "ESP32-ENV-01";
const uint16_t DISCOVERY_PORT = 5051;
const char* DISCOVER_MSG = "NAUTIGUARD_DISCOVER";
const char* SERVER_REPLY = "NAUTIGUARD_SERVER ";
const int HTTP_TIMEOUT_MS = 2000;
const int FAILS_BEFORE_REDISCOVER = 3;

// ---------------- Pins ----------------
const int PIN_MQ2    = 34;
const int PIN_DHT    = 4;
const int PIN_FLAME  = 27;
const int PIN_LED    = 25;
const int PIN_LED_ONBOARD = 2;   // blue LED on the ESP32 board; mirrors the alarm LED
const int PIN_BUZZER = 26;

// ---------------- Sensor configuration ----------------
#define DHT_TYPE DHT11
const bool FLAME_ACTIVE_LOW = true;
const bool FLAME_SENSOR_FITTED = true;

const unsigned long SAMPLE_INTERVAL_MS = 2000;
const unsigned long MQ2_WARMUP_MS      = 60000;
const int  MQ2_SAMPLES                 = 16;

const int MQ2_WARN_RISE    = 400;
const int MQ2_HAZARD_RISE  = 1000;
const int MQ2_HYSTERESIS   = 100;

const float TEMP_WARN_C    = 40.0;
const float TEMP_HAZARD_C  = 47.0;
const float TEMP_HYST_C    = 1.0;

const int FLAME_CONFIRM_SAMPLES = 2;
const unsigned long FORCE_TIMEOUT_MS = 30000;

// ---------------- Types ----------------
enum Status { SAFE = 0, WARNING = 1, HAZARD = 2, EMERGENCY = 3 };
const char* STATUS_NAMES[] = { "SAFE", "WARNING", "HAZARD", "EMERGENCY" };

enum NetState { NET_NO_WIFI = 0, NET_SEARCHING = 1, NET_OK = 2, NET_FAIL = 3 };
const char* NET_NAMES[] = { "NO-WIFI", "SEARCHING", "OK", "SEND-FAIL" };

struct Reading {
  float temperatureC;
  float humidityPercent;
  bool  dhtOk;
  int   mq2Raw;
  int   mq2MilliVolts;
  bool  mq2Ok;
  bool  flameDetected;
};

struct Payload { char json[384]; };

// ---------------- Sensor state ----------------
DHT dht(PIN_DHT, DHT_TYPE);

unsigned long bootMs = 0;
unsigned long lastSampleMs = 0;
bool  warmedUp = false;
long  baselineSum = 0;
int   baselineCount = 0;
int   mq2Baseline = -1;
int   flameStreak = 0;
bool  flameSeenThisWindow = false;   // set by watchFlame() at any moment between samples
bool  flameSeenLastWindow = false;   // for the serial display

bool gasWarnLatched = false, gasHazardLatched = false;
bool tempWarnLatched = false, tempHazardLatched = false;

Status currentStatus = SAFE;
int  forcedStatus = -1;
unsigned long forcedSinceMs = 0;
String reason = "normal";

// ---------------- Network state (owned by netTask) ----------------
QueueHandle_t netQueue;
volatile NetState netState = NET_NO_WIFI;
volatile uint32_t sentCount = 0, failCount = 0;
volatile int lastHttpCode = 0;
IPAddress serverIp;
volatile uint16_t serverPort = 0;
uint32_t sequence = 0;

// =====================================================================
// Sensors
// =====================================================================
int readMq2Raw(int* milliVolts) {
  long rawSum = 0, mvSum = 0;
  for (int i = 0; i < MQ2_SAMPLES; i++) {
    rawSum += analogRead(PIN_MQ2);
    mvSum  += analogReadMilliVolts(PIN_MQ2);
    delayMicroseconds(200);
  }
  *milliVolts = mvSum / MQ2_SAMPLES;
  return rawSum / MQ2_SAMPLES;
}

// Called on every loop() pass. Flames flicker and IR remotes pulse, so a single
// read every 2 s misses them; instead remember if the input was active at ANY moment.
void watchFlame() {
  if (!FLAME_SENSOR_FITTED) return;
  int level = digitalRead(PIN_FLAME);
  if (FLAME_ACTIVE_LOW ? (level == LOW) : (level == HIGH)) flameSeenThisWindow = true;
}

// Once per sample: flame is confirmed after FLAME_CONFIRM_SAMPLES windows in a row with activity.
bool readFlame() {
  if (!FLAME_SENSOR_FITTED) return false;
  bool seen = flameSeenThisWindow;
  flameSeenThisWindow = false;
  flameSeenLastWindow = seen;
  flameStreak = seen ? flameStreak + 1 : 0;
  return flameStreak >= FLAME_CONFIRM_SAMPLES;
}

bool hysteresis(bool latched, float value, float on, float hyst) {
  if (latched) return value >= on - hyst;
  return value >= on;
}

Reading takeReading() {
  Reading r;
  r.humidityPercent = dht.readHumidity();
  r.temperatureC    = dht.readTemperature();
  r.dhtOk = !(isnan(r.humidityPercent) || isnan(r.temperatureC));
  r.mq2Raw = readMq2Raw(&r.mq2MilliVolts);
  r.mq2Ok = r.mq2Raw > 20 && r.mq2Raw < 4090;
  r.flameDetected = readFlame();
  return r;
}

Status classify(const Reading& r) {
  bool gasWarn = false, gasHazard = false;
  if (warmedUp && r.mq2Ok && mq2Baseline >= 0) {
    int rise = r.mq2Raw - mq2Baseline;
    gasHazardLatched = hysteresis(gasHazardLatched, rise, MQ2_HAZARD_RISE, MQ2_HYSTERESIS);
    gasWarnLatched   = hysteresis(gasWarnLatched,   rise, MQ2_WARN_RISE,   MQ2_HYSTERESIS);
    gasHazard = gasHazardLatched;
    gasWarn   = gasWarnLatched;
  }

  bool tempWarn = false, tempHazard = false;
  if (r.dhtOk) {
    tempHazardLatched = hysteresis(tempHazardLatched, r.temperatureC, TEMP_HAZARD_C, TEMP_HYST_C);
    tempWarnLatched   = hysteresis(tempWarnLatched,   r.temperatureC, TEMP_WARN_C,   TEMP_HYST_C);
    tempHazard = tempHazardLatched;
    tempWarn   = tempWarnLatched;
  }
  bool flame = r.flameDetected;

  if (flame && (gasWarn || tempWarn))      { reason = "flame + smoke/heat"; return EMERGENCY; }
  if (gasHazard && tempHazard)             { reason = "gas + high temperature"; return EMERGENCY; }
  if (flame)                               { reason = "flame detected"; return HAZARD; }
  if (gasHazard)                           { reason = "high gas/smoke"; return HAZARD; }
  if (tempHazard)                          { reason = "high temperature"; return HAZARD; }
  if (gasWarn)                             { reason = "gas/smoke rising"; return WARNING; }
  if (tempWarn)                            { reason = "temperature rising"; return WARNING; }
  if (!r.dhtOk)                            { reason = "DHT11 read failed"; return WARNING; }
  if (!r.mq2Ok)                            { reason = "MQ-2 signal out of range"; return WARNING; }

  reason = warmedUp ? "normal" : "MQ-2 warming up";
  return SAFE;
}

void driveOutputs(Status s, unsigned long now) {
  bool led = false, buzz = false;
  switch (s) {
    case SAFE:      break;
    case WARNING:   led = (now % 2000) < 1000; break;
    case HAZARD:    led = true; buzz = (now % 1000) < 200; break;
    case EMERGENCY: led = (now % 250) < 125; buzz = (now % 500) < 350; break;
  }
  digitalWrite(PIN_LED, led ? HIGH : LOW);
  digitalWrite(PIN_LED_ONBOARD, led ? HIGH : LOW);
  digitalWrite(PIN_BUZZER, buzz ? HIGH : LOW);
}

// =====================================================================
// Network task (runs on its own; talks to the main loop through netQueue)
// =====================================================================
bool discoverServer() {
  WiFiUDP udp;
  if (!udp.begin(DISCOVERY_PORT + 1)) return false;
  IPAddress targets[2] = { WiFi.broadcastIP(), IPAddress(255, 255, 255, 255) };
  for (IPAddress t : targets) {
    udp.beginPacket(t, DISCOVERY_PORT);
    udp.print(DISCOVER_MSG);
    udp.endPacket();
  }
  unsigned long t0 = millis();
  while (millis() - t0 < 1500) {
    if (udp.parsePacket() > 0) {
      char buf[64];
      int len = udp.read(buf, sizeof(buf) - 1);
      buf[len > 0 ? len : 0] = '\0';
      size_t prefix = strlen(SERVER_REPLY);
      if (strncmp(buf, SERVER_REPLY, prefix) == 0) {
        int port = atoi(buf + prefix);
        if (port > 0 && port < 65536) {
          serverIp = udp.remoteIP();
          serverPort = port;
          udp.stop();
          return true;
        }
      }
    }
    vTaskDelay(pdMS_TO_TICKS(20));
  }
  udp.stop();
  return false;
}

bool postReading(const char* json) {
  HTTPClient http;
  String url = "http://" + serverIp.toString() + ":" + String(serverPort) + "/api/readings";
  http.setConnectTimeout(HTTP_TIMEOUT_MS);
  http.setTimeout(HTTP_TIMEOUT_MS);
  if (!http.begin(url)) { lastHttpCode = -1; return false; }
  http.addHeader("Content-Type", "application/json");
  int code = http.POST((uint8_t*)json, strlen(json));
  http.end();
  lastHttpCode = code;
  return code == 200;
}

void netTask(void*) {
  const bool manualServer = strlen(SERVER_HOST) > 0;
  bool wasConnected = false;
  int consecutiveFails = 0;
  Payload p;

  for (;;) {
    bool connected = WiFi.status() == WL_CONNECTED;
    if (connected != wasConnected) {
      wasConnected = connected;
      if (connected) Serial.printf(">> Wi-Fi connected to \"%s\", ESP32 IP %s\n", WIFI_SSID, WiFi.localIP().toString().c_str());
      else           Serial.println(">> Wi-Fi disconnected - local alarm still active, reconnecting...");
    }
    if (!connected) { netState = NET_NO_WIFI; vTaskDelay(pdMS_TO_TICKS(500)); continue; }

    if (serverPort == 0) {
      netState = NET_SEARCHING;
      bool found = false;
      if (manualServer) {
        found = serverIp.fromString(SERVER_HOST);
        if (found) serverPort = SERVER_PORT;
      } else {
        found = discoverServer();
      }
      if (!found) { vTaskDelay(pdMS_TO_TICKS(2000)); continue; }
      Serial.printf(">> Java server at %s:%u\n", serverIp.toString().c_str(), (unsigned)serverPort);
    }

    if (xQueueReceive(netQueue, &p, pdMS_TO_TICKS(1000)) != pdTRUE) continue;

    if (postReading(p.json)) {
      sentCount++;
      consecutiveFails = 0;
      netState = NET_OK;
    } else {
      failCount++;
      netState = NET_FAIL;
      if (++consecutiveFails >= FAILS_BEFORE_REDISCOVER && !manualServer) {
        Serial.println(">> Server not answering - searching again");
        serverPort = 0;
        consecutiveFails = 0;
      }
    }
  }
}

// =====================================================================
// Serial UI
// =====================================================================
void printThresholds() {
  Serial.println("---- configuration ----");
  Serial.printf("MQ-2 baseline : %s\n", mq2Baseline >= 0 ? String(mq2Baseline).c_str() : "not set (warming up)");
  Serial.printf("MQ-2 WARNING  : baseline + %d raw\n", MQ2_WARN_RISE);
  Serial.printf("MQ-2 HAZARD   : baseline + %d raw\n", MQ2_HAZARD_RISE);
  Serial.printf("Temp WARNING  : >= %.1f C\n", TEMP_WARN_C);
  Serial.printf("Temp HAZARD   : >= %.1f C\n", TEMP_HAZARD_C);
  Serial.printf("Flame sensor  : %s, active %s\n", FLAME_SENSOR_FITTED ? "fitted" : "not fitted",
                FLAME_ACTIVE_LOW ? "LOW" : "HIGH");
  Serial.println("-----------------------");
}

void printNetwork() {
  Serial.println("---- network ----");
  Serial.printf("Wi-Fi   : %s (%s)\n", WIFI_SSID, WiFi.status() == WL_CONNECTED ? "connected" : "not connected");
  if (WiFi.status() == WL_CONNECTED)
    Serial.printf("ESP32 IP: %s  RSSI %d dBm\n", WiFi.localIP().toString().c_str(), WiFi.RSSI());
  if (serverPort) Serial.printf("Server  : %s:%u\n", serverIp.toString().c_str(), (unsigned)serverPort);
  else            Serial.println("Server  : not found yet");
  Serial.printf("Sent %lu, failed %lu, last HTTP code %d\n", (unsigned long)sentCount, (unsigned long)failCount, lastHttpCode);
  Serial.println("-----------------");
}

void printHelp() {
  Serial.println("Commands: h help | s thresholds | c recalibrate MQ-2 | 0-3 force status | x stop forcing | n network");
}

void startCalibration() {
  baselineSum = 0;
  baselineCount = 0;
  mq2Baseline = -1;
  warmedUp = false;
  bootMs = millis();
  gasWarnLatched = gasHazardLatched = false;
  Serial.printf(">> MQ-2 calibration started (%lu s). Keep the sensor in clean air.\n", MQ2_WARMUP_MS / 1000);
}

void handleSerial() {
  while (Serial.available()) {
    char c = Serial.read();
    switch (c) {
      case 'h': printHelp(); break;
      case 's': printThresholds(); break;
      case 'n': printNetwork(); break;
      case 'c': startCalibration(); break;
      case '0': case '1': case '2': case '3':
        forcedStatus = c - '0';
        forcedSinceMs = millis();
        Serial.printf(">> Forcing %s for up to %lu s (send x to stop)\n",
                      STATUS_NAMES[forcedStatus], FORCE_TIMEOUT_MS / 1000);
        break;
      case 'x':
        forcedStatus = -1;
        Serial.println(">> Forcing stopped");
        break;
      default: break;
    }
  }
}

void buildJson(const Reading& r, Status s, unsigned long now, Payload* p) {
  char temp[16], hum[16];
  if (r.dhtOk) {
    snprintf(temp, sizeof(temp), "%.1f", r.temperatureC);
    snprintf(hum, sizeof(hum), "%.1f", r.humidityPercent);
  } else {
    strcpy(temp, "null");
    strcpy(hum, "null");
  }
  snprintf(p->json, sizeof(p->json),
           "{\"deviceId\":\"%s\",\"seq\":%lu,\"uptimeMs\":%lu,"
           "\"temperatureC\":%s,\"humidityPercent\":%s,"
           "\"mq2Raw\":%d,\"mq2Baseline\":%d,\"flameDetected\":%s,"
           "\"localStatus\":\"%s\",\"reason\":\"%s\",\"forced\":%s,\"rssi\":%d}",
           DEVICE_ID, (unsigned long)sequence, now, temp, hum,
           r.mq2Raw, mq2Baseline, r.flameDetected ? "true" : "false",
           STATUS_NAMES[s], reason.c_str(), forcedStatus >= 0 ? "true" : "false",
           WiFi.status() == WL_CONNECTED ? WiFi.RSSI() : 0);
}

void printReading(const Reading& r, Status s, unsigned long now) {
  Serial.printf("[%6lus] ", now / 1000);
  if (r.dhtOk) Serial.printf("T=%.1fC H=%.0f%% ", r.temperatureC, r.humidityPercent);
  else         Serial.print("T=--   H=--  ");
  Serial.printf("MQ2=%4d (%4dmV", r.mq2Raw, r.mq2MilliVolts);
  if (mq2Baseline >= 0) Serial.printf(", %+d", r.mq2Raw - mq2Baseline);
  Serial.print(") ");
  Serial.printf("Flame=%s ", r.flameDetected ? "YES" : flameSeenLastWindow ? "ir?" : "no");
  Serial.printf("=> %s (%s)%s ", STATUS_NAMES[s], reason.c_str(), forcedStatus >= 0 ? " [FORCED]" : "");
  Serial.printf("net=%s sent=%lu\n", NET_NAMES[netState], (unsigned long)sentCount);
}

// =====================================================================
// Arduino entry points
// =====================================================================
void setup() {
  Serial.begin(115200);
  delay(500);

  pinMode(PIN_LED, OUTPUT);
  pinMode(PIN_LED_ONBOARD, OUTPUT);
  pinMode(PIN_BUZZER, OUTPUT);
  pinMode(PIN_FLAME, INPUT_PULLUP);
  digitalWrite(PIN_LED, LOW);
  digitalWrite(PIN_LED_ONBOARD, LOW);
  digitalWrite(PIN_BUZZER, LOW);
  analogReadResolution(12);

  dht.begin();

  Serial.println();
  Serial.println("=========================================");
  Serial.println(" NAUTIGUARD Module 2 - Phase 3 Wi-Fi");
  Serial.println("=========================================");

  Serial.println("Self test: LEDs + buzzer ON for 0.3 s");
  digitalWrite(PIN_LED, HIGH);
  digitalWrite(PIN_LED_ONBOARD, HIGH);
  digitalWrite(PIN_BUZZER, HIGH);
  delay(300);
  digitalWrite(PIN_LED, LOW);
  digitalWrite(PIN_LED_ONBOARD, LOW);
  digitalWrite(PIN_BUZZER, LOW);

  WiFi.mode(WIFI_STA);
  WiFi.setSleep(false);
  WiFi.setAutoReconnect(true);
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
  Serial.printf("Connecting to Wi-Fi \"%s\"...\n", WIFI_SSID);

  netQueue = xQueueCreate(1, sizeof(Payload));
  xTaskCreatePinnedToCore(netTask, "net", 8192, nullptr, 1, nullptr, 0);

  printThresholds();
  printHelp();
  startCalibration();
}

void loop() {
  handleSerial();                    // must run before reading the clock (forcedSinceMs may be set here)
  watchFlame();
  unsigned long now = millis();

  if (forcedStatus >= 0 && now - forcedSinceMs >= FORCE_TIMEOUT_MS) {
    forcedStatus = -1;
    Serial.println(">> Forcing timed out");
  }

  if (now - lastSampleMs >= SAMPLE_INTERVAL_MS) {
    lastSampleMs = now;
    Reading r = takeReading();

    if (!warmedUp) {
      if (now - bootMs >= MQ2_WARMUP_MS / 2 && r.mq2Ok) {
        baselineSum += r.mq2Raw;
        baselineCount++;
      }
      if (now - bootMs >= MQ2_WARMUP_MS) {
        if (baselineCount > 0) {
          warmedUp = true;
          mq2Baseline = baselineSum / baselineCount;
          Serial.printf(">> MQ-2 warm-up done. Baseline = %d raw\n", mq2Baseline);
        } else {
          Serial.println(">> MQ-2 calibration FAILED: signal stuck at 0 or 4095. Check wiring/divider. Retrying.");
          startCalibration();
        }
      }
    }

    Status real = classify(r);
    if (forcedStatus >= 0) {
      currentStatus = (Status)forcedStatus;
      reason = "manual test";
    } else {
      currentStatus = real;
    }

    sequence++;
    Payload p;
    buildJson(r, currentStatus, now, &p);
    xQueueOverwrite(netQueue, &p);   // always keep only the newest reading

    printReading(r, currentStatus, now);
  }

  driveOutputs(currentStatus, now);
}
