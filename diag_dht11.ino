/*
 * NAUTIGUARD - DHT11 wiring diagnostic
 * Checks the DATA line on GPIO4 and runs the DHT11 handshake by hand,
 * printing exactly which step fails.
 */
const int PIN = 4;

int idleWith(int mode) {
  pinMode(PIN, mode);
  delay(50);
  int highs = 0;
  for (int i = 0; i < 100; i++) { highs += digitalRead(PIN); delayMicroseconds(100); }
  return highs;   // out of 100
}

// Wait while pin == level; return microseconds waited, or -1 on timeout.
long waitWhile(int level, long timeoutUs) {
  unsigned long t0 = micros();
  while (digitalRead(PIN) == level) {
    if ((long)(micros() - t0) > timeoutUs) return -1;
  }
  return micros() - t0;
}

void setup() {
  Serial.begin(115200);
  delay(500);
  Serial.println("\n=== DHT11 diagnostic on GPIO4 ===");
}

void loop() {
  int pd = idleWith(INPUT_PULLDOWN);
  int pu = idleWith(INPUT_PULLUP);
  Serial.printf("Idle level  pulldown:%3d%% high  pullup:%3d%% high  -> ", pd, pu);
  if (pd > 90)       Serial.println("line is pulled HIGH by the module (power + DATA wire OK)");
  else if (pu < 10)  Serial.println("line is stuck LOW (DATA shorted to GND, or wrong pin)");
  else               Serial.println("line FLOATS (DATA wire not reaching GPIO4, or module not powered)");

  // Manual handshake: host pulls low 20 ms, releases, sensor should answer 80us LOW + 80us HIGH.
  pinMode(PIN, OUTPUT);
  digitalWrite(PIN, LOW);
  delay(20);
  pinMode(PIN, INPUT_PULLUP);
  noInterrupts();
  long a = waitWhile(HIGH, 200);   // sensor should pull low within ~40us
  long b = (a >= 0) ? waitWhile(LOW, 200)  : -1;
  long c = (b >= 0) ? waitWhile(HIGH, 200) : -1;
  interrupts();
  if (a < 0)      Serial.println("Handshake   : NO RESPONSE from sensor");
  else if (b < 0 || c < 0) Serial.printf("Handshake   : partial response (a=%ld b=%ld c=%ld us)\n", a, b, c);
  else            Serial.printf("Handshake   : sensor RESPONDED (%ldus low, %ldus high) - sensor is alive\n", b, c);
  Serial.println();
  delay(2000);
}
