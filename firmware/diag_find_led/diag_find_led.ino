/*
 * NAUTIGUARD - red LED wiring helper (no Wi-Fi, so the ADC works on P25).
 * Loop: (1) measure P25 with the weak internal pull-up, (2) drive P25 HIGH for 2 s.
 *   ~3.1 V in step 1 : no LED circuit reaches GND (open wire, LED backwards, or no GND)
 *   ~1.5-2.7 V       : LED + resistor to GND is connected - LED lights in step 2
 * GPIO2 (on-board blue LED) is measured as a reference.
 */
#include "driver/rtc_io.h"

int measurePullup(int pin) {
  pinMode(pin, INPUT);
  analogReadMilliVolts(pin);                 // puts the pad in analog (RTC) mode
  rtc_gpio_pulldown_dis((gpio_num_t)pin);
  rtc_gpio_pullup_en((gpio_num_t)pin);
  delay(30);
  long s = 0;
  for (int i = 0; i < 32; i++) s += analogReadMilliVolts(pin);
  rtc_gpio_pullup_dis((gpio_num_t)pin);
  return s / 32;
}

void setup() {
  Serial.begin(115200);
  delay(500);
  Serial.println("\n=== red LED helper ===");
}

void loop() {
  int ref = measurePullup(2);
  int mv = measurePullup(25);
  Serial.printf("P25 = %4d mV -> %s   (blue reference P2 = %d mV)\n", mv,
                mv < 300 ? "SHORTED TO GND" : mv < 2900 ? "LED CONNECTED OK" : "no LED circuit", ref);

  pinMode(25, OUTPUT);
  digitalWrite(25, HIGH);                    // LED should be visibly ON now
  delay(2000);
  digitalWrite(25, LOW);
  delay(300);
}
