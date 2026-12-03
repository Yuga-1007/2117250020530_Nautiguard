/*
 * NAUTIGUARD - LED wiring test: P25 stays HIGH (3.3 V) continuously.
 * The red LED must be ON. Also reports the P34 (MQ-2) voltage.
 */
void setup() {
  Serial.begin(115200);
  pinMode(25, OUTPUT);
  digitalWrite(25, HIGH);
}

void loop() {
  long sum = 0;
  for (int i = 0; i < 32; i++) sum += analogReadMilliVolts(34);
  Serial.printf("P25 = HIGH (LED should be ON) | P34 = %ld mV\n", sum / 32);
  delay(1000);
}
