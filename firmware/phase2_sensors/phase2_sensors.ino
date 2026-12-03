/*
 * NAUTIGUARD - Module 2: Environmental Hazard Detection
 * Phase 2 - Sensor firmware (MQ-2, DHT11, flame sensor, LED + buzzer)
 *
 * Board     : ESP32 DevKit V1  (Arduino IDE: "ESP32 Dev Module")
 * Libraries : "DHT sensor library" by Adafruit (+ "Adafruit Unified Sensor")
 * Serial    : 115200 baud
 *
 * Wiring (see WIRING.md in this folder):
 *   MQ-2 AO    -> 10k -> GPIO34 -> 20k -> GND   (5V -> 3.33V divider, REQUIRED)
 *   DHT11 DATA -> GPIO4    (power the DHT11 from 3.3V)
 *   Flame DO   -> GPIO27   (power the flame module from 3.3V)
 *   Red LED    -> GPIO25 -> 220R -> LED -> GND
 *   Buzzer +   -> GPIO26,  Buzzer - -> GND
 *
 * Serial Monitor commands (send with "Newline"):
 *   h  help             s  show thresholds/baseline
 *   c  recalibrate MQ-2 baseline (do this in clean air)
 *   0  force SAFE    1  force WARNING    2  force HAZARD    3  force EMERGENCY
 *   x  stop forcing (back to real sensor classification)
 * Forcing a state lets you test the buzzer/LED WITHOUT creating real smoke,
 * gas or fire. Educational prototype - not a certified safety device.
 */

#include <DHT.h>

// ---------------- Pins ----------------
const int PIN_MQ2    = 34;   // ADC1, input only
const int PIN_DHT    = 4;
const int PIN_FLAME  = 27;
const int PIN_LED    = 25;
const int PIN_BUZZER = 26;

// ---------------- Configuration ----------------
#define DHT_TYPE DHT11
const bool FLAME_ACTIVE_LOW = true;        // most flame modules pull DO LOW on detection
const bool FLAME_SENSOR_FITTED = true;     // set false if the optional sensor is not connected

const unsigned long SAMPLE_INTERVAL_MS = 2000;   // DHT11 needs >= 1 s between reads
const unsigned long MQ2_WARMUP_MS      = 60000;  // demo warm-up; a new MQ-2 needs ~24-48 h burn-in
const int  MQ2_SAMPLES                 = 16;     // ADC readings averaged per sample

// MQ-2 thresholds are raw-ADC rises above the clean-air baseline (0..4095 scale).
// They are NOT ppm. Tune them after observing your own sensor.
const int MQ2_WARN_RISE    = 400;
const int MQ2_HAZARD_RISE  = 1000;
const int MQ2_HYSTERESIS   = 100;

// DHT11 measures 0-50 C, so thresholds must stay inside that range.
const float TEMP_WARN_C    = 40.0;
const float TEMP_HAZARD_C  = 47.0;
const float TEMP_HYST_C    = 1.0;

const int FLAME_CONFIRM_SAMPLES = 2;       // consecutive detections before trusting the flame input
const unsigned long FORCE_TIMEOUT_MS = 30000;

// ---------------- Types ----------------
enum Status { SAFE = 0, WARNING = 1, HAZARD = 2, EMERGENCY = 3 };
const char* STATUS_NAMES[] = { "SAFE", "WARNING", "HAZARD", "EMERGENCY" };

struct Reading {
  float temperatureC;
  float humidityPercent;
  bool  dhtOk;
  int   mq2Raw;
  int   mq2MilliVolts;
  bool  mq2Ok;
  bool  flameDetected;
};

// ---------------- State ----------------
DHT dht(PIN_DHT, DHT_TYPE);

unsigned long bootMs = 0;
unsigned long lastSampleMs = 0;
bool  warmedUp = false;
long  baselineSum = 0;
int   baselineCount = 0;
int   mq2Baseline = -1;
int   flameStreak = 0;

bool gasWarnLatched = false, gasHazardLatched = false;
bool tempWarnLatched = false, tempHazardLatched = false;

Status currentStatus = SAFE;
int  forcedStatus = -1;                  // -1 = not forcing
unsigned long forcedSinceMs = 0;
String reason = "normal";

// ---------------- Helpers ----------------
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

bool readFlame() {
  if (!FLAME_SENSOR_FITTED) return false;
  int level = digitalRead(PIN_FLAME);
  bool raw = FLAME_ACTIVE_LOW ? (level == LOW) : (level == HIGH);
  flameStreak = raw ? flameStreak + 1 : 0;
  return flameStreak >= FLAME_CONFIRM_SAMPLES;
}

// Latching threshold with hysteresis: turns on at `on`, off below `on - hyst`.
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
  // 0 = probably disconnected/divider open; 4095 = saturated (check divider!)
  r.mq2Ok = r.mq2Raw > 20 && r.mq2Raw < 4090;
  r.flameDetected = readFlame();
  return r;
}

Status classify(const Reading& r) {
  // --- per-sensor levels ---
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

  // --- combination rules ---
  // EMERGENCY: flame confirmed by gas/smoke or heat, or gas hazard together with heat hazard
  if (flame && (gasWarn || tempWarn))      { reason = "flame + smoke/heat"; return EMERGENCY; }
  if (gasHazard && tempHazard)             { reason = "gas + high temperature"; return EMERGENCY; }
  // HAZARD: any single high-risk condition
  if (flame)                               { reason = "flame detected"; return HAZARD; }
  if (gasHazard)                           { reason = "high gas/smoke"; return HAZARD; }
  if (tempHazard)                          { reason = "high temperature"; return HAZARD; }
  // WARNING: one preliminary threshold, or a sensor fault
  if (gasWarn)                             { reason = "gas/smoke rising"; return WARNING; }
  if (tempWarn)                            { reason = "temperature rising"; return WARNING; }
  if (!r.dhtOk)                            { reason = "DHT11 read failed"; return WARNING; }
  if (!r.mq2Ok)                            { reason = "MQ-2 signal out of range"; return WARNING; }

  reason = warmedUp ? "normal" : "MQ-2 warming up";
  return SAFE;
}

// Non-blocking LED/buzzer patterns, called every loop().
void driveOutputs(Status s, unsigned long now) {
  bool led = false, buzz = false;
  switch (s) {
    case SAFE:      break;
    case WARNING:   led = (now % 2000) < 1000; break;                    // slow blink, silent
    case HAZARD:    led = true; buzz = (now % 1000) < 200; break;        // solid LED, short beep each second
    case EMERGENCY: led = (now % 250) < 125; buzz = (now % 500) < 350; break; // fast blink, rapid beeps
  }
  digitalWrite(PIN_LED, led ? HIGH : LOW);
  digitalWrite(PIN_BUZZER, buzz ? HIGH : LOW);
}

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

void printHelp() {
  Serial.println("Commands: h help | s thresholds | c recalibrate MQ-2 | 0-3 force status | x stop forcing");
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
      default: break;   // ignore newlines and unknown characters
    }
  }
}

void printReading(const Reading& r, Status s, unsigned long now) {
  Serial.printf("[%6lus] ", now / 1000);
  if (r.dhtOk) Serial.printf("T=%.1fC H=%.0f%% ", r.temperatureC, r.humidityPercent);
  else         Serial.print("T=--   H=--  ");
  Serial.printf("MQ2=%4d (%4dmV", r.mq2Raw, r.mq2MilliVolts);
  if (mq2Baseline >= 0) Serial.printf(", %+d", r.mq2Raw - mq2Baseline);
  Serial.print(") ");
  Serial.printf("Flame=%s ", r.flameDetected ? "YES" : "no");
  Serial.printf("=> %s (%s)%s\n", STATUS_NAMES[s], reason.c_str(), forcedStatus >= 0 ? " [FORCED]" : "");

  // Machine-readable line; Phase 3 will send this same JSON to the Java server.
  Serial.printf("JSON {\"deviceId\":\"ESP32-ENV-01\",\"uptimeMs\":%lu,", now);
  if (r.dhtOk) Serial.printf("\"temperatureC\":%.1f,\"humidityPercent\":%.1f,", r.temperatureC, r.humidityPercent);
  else         Serial.print("\"temperatureC\":null,\"humidityPercent\":null,");
  Serial.printf("\"mq2Raw\":%d,\"flameDetected\":%s,\"status\":\"%s\"}\n",
                r.mq2Raw, r.flameDetected ? "true" : "false", STATUS_NAMES[s]);
}

// ---------------- Arduino entry points ----------------
void setup() {
  Serial.begin(115200);
  delay(500);

  pinMode(PIN_LED, OUTPUT);
  pinMode(PIN_BUZZER, OUTPUT);
  pinMode(PIN_FLAME, INPUT_PULLUP);
  digitalWrite(PIN_LED, LOW);
  digitalWrite(PIN_BUZZER, LOW);
  analogReadResolution(12);              // 0..4095

  dht.begin();

  Serial.println();
  Serial.println("=========================================");
  Serial.println(" NAUTIGUARD Module 2 - Phase 2 sensors");
  Serial.println("=========================================");

  // Power-on self test: LED and buzzer on briefly so you can confirm the wiring.
  Serial.println("Self test: LED + buzzer ON for 0.3 s");
  digitalWrite(PIN_LED, HIGH);
  digitalWrite(PIN_BUZZER, HIGH);
  delay(300);
  digitalWrite(PIN_LED, LOW);
  digitalWrite(PIN_BUZZER, LOW);

  printThresholds();
  printHelp();
  startCalibration();
}

void loop() {
  handleSerial();                    // must run before reading the clock (forcedSinceMs may be set here)
  unsigned long now = millis();

  if (forcedStatus >= 0 && now - forcedSinceMs >= FORCE_TIMEOUT_MS) {
    forcedStatus = -1;
    Serial.println(">> Forcing timed out");
  }

  if (now - lastSampleMs >= SAMPLE_INTERVAL_MS) {
    lastSampleMs = now;
    Reading r = takeReading();

    // Baseline = average over the second half of the warm-up period.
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
          // Never accept a stuck 0 / 4095 signal as the clean-air baseline.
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
    printReading(r, currentStatus, now);
  }

  driveOutputs(currentStatus, now);
}
