# NAUTIGUARD Module 2: Environmental Hazard Detection
## Integration Test Report, Demonstration Plan and Limitations

**Test dates:** 29–30 November 2026
**Hardware:** 38-pin NodeMCU-32 (ESP32), MQ-2, DHT11, IR flame sensor, red LED + 220 Ω, 10 kΩ/20 kΩ divider
**Software:**
- ESP32 firmware: Arduino C++, ESP32 core 4.0.0
- Java backend and dashboard: JDK 17, Eclipse project `NautiGuard`
- Database: MySQL 8.0.46, database `nautiguard`

Diagrams: `architecture.svg` (system architecture) and `wiring.svg` (wiring), both in this folder.

---

## 1. System summary

| Layer | Implementation |
|---|---|
| Sensors | MQ-2 (gas/smoke, analog via divider), DHT11 (temperature/humidity), IR flame sensor (digital) |
| Edge device | ESP32 reads sensors every 2 s, classifies locally, and drives the red LED plus the on-board blue LED. The alarm still works without Wi-Fi. |
| Communication | Wi-Fi, HTTP POST JSON to port 5050. The server is found automatically by UDP broadcast on port 5051. |
| Java backend | Validates readings, classifies them (Java is the authoritative status), raises alerts and detects offline devices |
| Database | MySQL `nautiguard`: tables `devices`, `sensor_readings`, `alerts`, written over JDBC on a background thread |
| Dashboard | Java Swing. Polls the server over Java RMI (port 1099) every second. |

### Classification rules (Java `HazardClassifier`)

| Status | Rule |
|---|---|
| SAFE | All readings normal |
| WARNING | Gas ≥ baseline + 400, **or** temperature ≥ 40 °C, **or** a sensor fault (DHT11 not responding, MQ-2 stuck at 0/4095) |
| HAZARD | Flame, **or** gas ≥ baseline + 1000, **or** temperature ≥ 47 °C |
| EMERGENCY | Flame **and** (gas or heat warning), **or** gas hazard **and** heat hazard |

- The status **rises immediately**. It only **falls after 3 consecutive calmer readings** (6 s), so alerts do not flicker.
- MQ-2 values are raw 12-bit ADC rises above a clean-air baseline. They are **not ppm**, because the sensor is not calibrated.
- The DHT11 range is 0–50 °C, so the temperature thresholds stay below 50 °C.

---

## 2. Unit tests: `com.nautiguard.test.ClassifierSelfTest`

**Result: 26 / 26 PASS.** Run it as a Java application in Eclipse; the output is a screenshot deliverable.

| ID | Case | Expected |
|---|---|---|
| TC01 | Normal air | SAFE |
| TC02 | MQ-2 warming (no baseline yet), raw 2500 | SAFE (gas not evaluated) |
| TC03 | Gas +500 | WARNING / GAS |
| TC04 | Gas +1200 | HAZARD / GAS |
| TC05 | Temperature 41 °C | WARNING / TEMPERATURE |
| TC06 | Temperature 48 °C | HAZARD / TEMPERATURE |
| TC07 | Flame only | HAZARD / FLAME |
| TC08 | Flame + gas +500 | EMERGENCY / COMBINED |
| TC09 | Flame + 42 °C | EMERGENCY / COMBINED |
| TC10 | Gas +1200 + 48 °C | EMERGENCY / COMBINED |
| TC11 | DHT11 not responding | WARNING / SENSOR_FAULT |
| TC12 | MQ-2 stuck at 4095 | WARNING / SENSOR_FAULT |
| TC13 | MQ-2 at 0 (disconnected) | WARNING / SENSOR_FAULT |
| TC14 | HAZARD forced on the device | HAZARD / MANUAL_TEST |
| TC15 | Gas +399 (boundary) | SAFE |
| TC16 | Gas +400 (boundary) | WARNING / GAS |
| TC17 | First normal reading | SAFE, no alert |
| TC18 | Gas hazard arrives | HAZARD immediately |
| TC19 | Alert raised | exactly one GAS / HAZARD alert |
| TC20–21 | 1st and 2nd calm reading | still HAZARD (debounce) |
| TC22 | 3rd calm reading | SAFE |
| TC23 | Recovery | RECOVERED event raised |
| TC24 | Acknowledge an alert | marked acknowledged |
| TC25 | Acknowledge unknown id | returns false |
| TC26 | WARNING then HAZARD | second (escalation) alert raised |

---

## 3. Integration tests on the real hardware

Alert numbers refer to rows in the MySQL `alerts` table.

| ID | Test | Steps | Expected | Actual result | Status |
|---|---|---|---|---|---|
| IT01 | ESP32 boots and runs | Upload Phase 1 sketch, open the serial monitor | Banner + counter every 1 s | ESP32-D0WD-V3, 240 MHz, 4 MB flash; counter OK | PASS |
| IT02 | DHT11 reading | Connect DHT11 to P4 | Plausible room values | 31.3–32.3 °C, 61–67 % RH | PASS |
| IT03 | MQ-2 warm-up and baseline | Power the MQ-2, wait about 10 min, send `c` | Reading settles, baseline set | Fell from 2855 to about 680; baseline 684 | PASS |
| IT04 | MQ-2 not disturbed by the alarm LED | Toggle P25 and P26, measure P34 | Change < 50 mV | Before the fix +1134 mV; after rewiring −5 mV | PASS (after fix) |
| IT05 | Local alarm patterns | Serial `1`/`2`/`3`/`x` | WARNING slow blink, HAZARD steady, EMERGENCY fast blink | Red + blue LEDs show all patterns | PASS |
| IT06 | Wi-Fi + automatic server discovery | Power on with the server running | `net=OK` without configuring an IP | Server found by UDP; ESP32 IP 10.44.160.32 | PASS |
| IT07 | Java receives readings | Watch the server console | 1 reading / 2 s, validated | 540 readings stored in about 22 min | PASS |
| IT08 | Java classification + alert | Force HAZARD (`2`) | JAVA: HAZARD, alert created | Alert #1 HAZARD MANUAL_TEST | PASS |
| IT09 | De-escalation debounce | Stop forcing (`x`) | SAFE only after 3 calm readings, RECOVERED alert | 2 readings "clearing", 3rd SAFE; alert #2 RECOVERED | PASS |
| IT10 | EMERGENCY path + dashboard | Force EMERGENCY (`3`) | Flashing red banner, alert | Alert #5 EMERGENCY; dashboard flashed | PASS |
| IT11 | Flame detection | TV remote IR at 2–5 cm for 6 s | Flame YES, HAZARD, LEDs on | Alert #11 HAZARD FLAME; 5 readings flame=YES; LEDs on; alert #12 RECOVERED | PASS (after fix) |
| IT12 | Offline detection | Unplug the ESP32 USB | DEVICE_OFFLINE after 10 s | Alerts #7 and #9 DEVICE_OFFLINE | PASS |
| IT13 | Automatic reconnect | Plug the ESP32 back in | Rediscovers the server, DEVICE_ONLINE | Alerts #8 and #10 DEVICE_ONLINE | PASS |
| IT14 | MySQL storage | Query the tables | Readings, alerts and device row stored | 3 tables, 540 readings, 12 alerts | PASS |
| IT15 | Acknowledge over RMI | `RmiTestClient ack 1` | Acknowledged in memory and in MySQL | Alert #1 `acknowledged = 1` | PASS |
| IT16 | Server restart keeps history | Restart ServerMain | Old alerts reloaded, new ids continue | 2 alerts reloaded; next alerts #3, #4 | PASS |
| IT17 | Dashboard SAFE view | Run DashboardMain | Live values, charts, alert table | Screenshot taken 30-11 00:08 | PASS |
| IT18 | Acknowledge from the dashboard | Select an open alert, click Acknowledge | Row turns "Yes", count decreases | Not yet done | TO DO |
| IT19 | MySQL unavailable | Stop the MySQL80 service while the server runs | Server keeps running, reconnects later | Not yet done | TO DO |
| IT20 | Buzzer | After the NPN transistor is added | Beep pattern per status | Not built (part missing) | OPEN |

> **Note on `server_status` in `sensor_readings`:** this column stores the *debounced* status. So the 2 readings after an event ends still show the previous status, by design (see IT09).

---

## 4. Problems found and fixed during integration

These are useful for the report's "challenges" section.

| # | Problem | Symptom | Root cause | Fix |
|---|---|---|---|---|
| 1 | Board would not boot | Endless `csum err` resets | Wired from a 30-pin diagram onto the 38-pin board, so wires landed on the flash pins (CMD/SD/CLK) | Rewired by the printed labels; flash pins are never used |
| 2 | MQ-2 stuck at 4095 | Flat maximum value | The MQ-2 GND was not connected to real ground (module LEDs off), so the output floated to 5 V | Gave the MQ-2 its own GND wire |
| 3 | False gas HAZARD that latched | Reading jumped +1300 when the alarm LED turned on | The 20 kΩ "GND" wire was on P25 (the LED pin) | Moved it to a real GND pin; verified with a coupling test |
| 4 | Red LED never lit | P25 measured as an open circuit (3148 mV) | LED circuit not connected on the breadboard | Rebuilt; P25 then read 1755 mV (LED present) |
| 5 | Flame not detected | Sensor LED blinked, ESP32 saw nothing | Firmware sampled once per 2 s; IR remotes and real flames pulse/flicker | Firmware now watches the pin continuously and latches between samples |
| 6 | Forced test stopped instantly | "Forcing timed out" at once | Unsigned time subtraction underflow (clock read before the command) | Read the clock after handling serial input |
| 7 | Bad baseline accepted | Baseline = 4095 | Calibration did not reject an out-of-range signal | Calibration fails and retries instead |
| 8 | ESP32 could not reach the server | `SEARCHING` | Windows Firewall Block rules for JDK 26 `java.exe` | Server runs on JDK 17, which is allowed through the firewall |

---

## 5. Demonstration script (about 10 minutes)

1. **Start:** run MySQL (service MySQL80), double-click `run-server.bat`, then `run-dashboard.bat`, then power the ESP32.
   - Show "ESP32 CONNECTED" on the server console and ONLINE on the dashboard.
   - Note: the MQ-2 needs about 10 min of warm-up. Power it before the demo starts, then send `c` in the serial monitor.
2. **Normal state:** the dashboard shows SAFE with live temperature, humidity and gas values and the trend charts.
3. **Flame:** point the TV remote at the flame sensor.
   - Red + blue LED on, dashboard HAZARD with the Flame tile showing YES.
   - A FLAME alert appears and is saved in MySQL.
   - Release the remote and show the recovery after 3 calm readings.
4. **Escalation levels:** in the serial monitor send `1` (WARNING), `3` (EMERGENCY, flashing banner, beep), then `x`. Point out the MANUAL_TEST labels in the alert history.
5. **Acknowledge:** select an open alert on the dashboard and click Acknowledge. Show it in MySQL Workbench (`queries.sql`, query 3).
6. **Connection loss:** unplug the ESP32. After about 10 s the dashboard shows ESP32 OFFLINE with a DEVICE_OFFLINE alert. Plug it back in and it reconnects automatically.
7. **Persistence:** restart the server. The alert history is still on the dashboard.

**Never** use real fire, smoke or gas for the demonstration.

---

## 6. Limitations

- **Not a certified safety device.** This is an educational prototype, not a certified fire, gas, naval or life-safety system.
- **MQ-2:**
  - Readings are not calibrated in ppm and respond to many gases (LPG, smoke, alcohol, H2).
  - It needs a 24–48 h first burn-in and about 10 min of warm-up after every power-up.
  - The baseline is lost on every restart; until warm-up finishes, the first-minute calibration can be too high.
- **DHT11:** low accuracy (±2 °C, ±5 % RH) and limited to 0–50 °C, so it cannot measure a real fire's temperature.
- **Flame sensor:** responds to any strong infrared (sunlight, IR remotes, some lamps) and only covers a narrow viewing angle.
- **Network:**
  - HTTP without encryption or authentication. Acceptable on a private lab hotspot, not on a shared network.
  - A single ESP32 device was tested. The design supports more device IDs, but the dashboard shows the first device.
- **Buzzer:** not yet fitted, because a transistor driver is required for the 6–12 V buzzer.
- **Power:** the board runs from USB; there is no battery backup.

## 7. Future enhancements (Phase 7 ML step)

1. **Collect labelled data.** MySQL already stores every reading with time, sensor values and status. Record sessions in clean air, near cooking, near an alcohol swab, and with the IR source. Add a `label` column for the true condition.
2. **Features:**
   - gas rise above the baseline and its rate of change (slope over 10–30 s);
   - temperature slope;
   - humidity;
   - the flame duty cycle (how much of each window the flame input was active).
3. **Model:** start with a small, explainable model, such as a decision tree or logistic regression. Train it in Java (for example with Weka) on the server, and compare it against the threshold rules (precision/recall on false alarms).
4. **TinyML on the ESP32:** only after the model is stable and small enough. Export the tree as `if/else` rules, or use TensorFlow Lite Micro, and keep the threshold rules as a safety fallback.
5. **Other improvements:**
   - store the MQ-2 baseline in ESP32 flash so it survives restarts;
   - add the buzzer through an NPN transistor;
   - HTTPS or a shared-secret token for readings;
   - support multiple devices on the dashboard;
   - replace the DHT11 with a DHT22 and add an MQ-135 for wider gas coverage.
