/*
 * NAUTIGUARD - diagnostic: which output pin disturbs the MQ-2 reading on P34?
 * Switches P25 (LED) and P26 (buzzer) one at a time and measures P34.
 */
const int PIN_MQ2 = 34;
const int OUTS[] = { 25, 26 };
const char* NAMES[] = { "P25 (LED)", "P26 (buzzer)" };

int readMv() {
  long sum = 0;
  for (int i = 0; i < 32; i++) { sum += analogReadMilliVolts(PIN_MQ2); delayMicroseconds(200); }
  return sum / 32;
}

void allLow() { for (int p : OUTS) { pinMode(p, OUTPUT); digitalWrite(p, LOW); } }

void setup() {
  Serial.begin(115200);
  delay(500);
  allLow();
  Serial.println("\n=== P34 coupling test ===");
}

void loop() {
  allLow();
  delay(800);
  int base = readMv();
  Serial.printf("all outputs LOW        : P34 = %4d mV\n", base);
  for (int k = 0; k < 2; k++) {
    allLow();
    digitalWrite(OUTS[k], HIGH);
    delay(800);
    int mv = readMv();
    Serial.printf("%-12s HIGH only : P34 = %4d mV  (change %+d mV)%s\n", NAMES[k], mv, mv - base,
                  abs(mv - base) > 100 ? "   <-- AFFECTS MQ-2" : "");
  }
  allLow();
  Serial.println();
  delay(1500);
}
