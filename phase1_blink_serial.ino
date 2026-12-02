/*
 * NAUTIGUARD - Module 2: Environmental Hazard Detection
 * Phase 1 - ESP32 setup test (LED blink + Serial output)
 *
 * Board : ESP32 DevKit V1  (Arduino IDE: "ESP32 Dev Module")
 * Needs : nothing except the USB cable. Uses the on-board blue LED (GPIO2).
 *
 * Expected result:
 *   - Blue on-board LED blinks once per second.
 *   - Serial Monitor (115200 baud) prints a counter every second.
 */

const int ONBOARD_LED = 2;          // DevKit V1 on-board LED
const unsigned long INTERVAL_MS = 1000;

unsigned long lastToggle = 0;
unsigned long counter = 0;
bool ledOn = false;

void setup() {
  Serial.begin(115200);
  delay(500);                       // give Serial Monitor time to attach
  pinMode(ONBOARD_LED, OUTPUT);
  digitalWrite(ONBOARD_LED, LOW);

  Serial.println();
  Serial.println("=====================================");
  Serial.println(" NAUTIGUARD Module 2 - Phase 1 test");
  Serial.println("=====================================");
  Serial.printf("Chip model : %s (rev %d)\n", ESP.getChipModel(), ESP.getChipRevision());
  Serial.printf("CPU cores  : %d @ %lu MHz\n", ESP.getChipCores(), (unsigned long)ESP.getCpuFreqMHz());
  Serial.printf("Flash size : %lu MB\n", (unsigned long)(ESP.getFlashChipSize() / (1024 * 1024)));
  Serial.println("Status     : ESP32 is running. LED should blink.");
  Serial.println();
}

void loop() {
  unsigned long now = millis();
  if (now - lastToggle >= INTERVAL_MS) {
    lastToggle = now;
    ledOn = !ledOn;
    digitalWrite(ONBOARD_LED, ledOn ? HIGH : LOW);
    counter++;
    Serial.printf("[%lu] uptime=%lus LED=%s\n", counter, now / 1000, ledOn ? "ON" : "OFF");
  }
}
