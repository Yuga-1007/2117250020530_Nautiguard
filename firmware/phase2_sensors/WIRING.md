# Phase 2 – Wiring and Test Steps

> **Our board is a 38-pin NodeMCU-32 (ai-thinker).** Its pins are printed `P4`, `P25`, `P34` and so on, which are the same as `D4`/`GPIO4`.
> Always wire by the **printed label**, never by position from a 30-pin diagram.
>
> Lessons from bring-up (29-11-2026):
> - **Never use `CMD`, `CLK`, `SD0`–`SD3`** (the pins nearest the USB). They connect to the flash chip, and the board falls into a `csum err` boot loop.
> - The top pin on the `EN`/`P34` side is **3V3**, not GND, even if a black wire is on it.
> - The MQ-2's **power LED must be on**. If it's off, its GND isn't connected, and AO floats to 5V, so P34 reads a flat 4095.
> - **MQ2 = 4095 with no variation** means a wiring fault, not gas.
> - **The MQ-2 reading jumps by ~1300 whenever the LED turns on**: the 20kΩ "GND" leg is sharing the **P25/LED** column, not real GND.
>   P25 at 0V looks like ground until the alarm switches it on, and then the alarm latches itself. Test with `2` (LED on) and `0` (LED off): the reading must not change.

## Wiring

| Component         | Connection                                                    |
| ----------------- | ------------------------------------------------------------- |
| MQ-2 VCC          | ESP32 **VIN (5V)**: the heater needs 5V                       |
| MQ-2 GND          | GND                                                           |
| MQ-2 AO           | **10kΩ → GPIO34 → 20kΩ → GND** (voltage divider)              |
| MQ-2 DO           | not used                                                      |
| DHT11 VCC         | 3V3                                                           |
| DHT11 DATA        | GPIO4                                                         |
| DHT11 GND         | GND                                                           |
| Flame VCC         | 3V3                                                           |
| Flame DO          | GPIO27                                                        |
| Flame GND         | GND                                                           |
| Red LED           | GPIO25 → 220Ω → LED long leg (+); LED short leg (−) → GND      |
| Active buzzer     | + → GPIO26, − → GND                                           |

### Why the MQ-2 divider is required
The MQ-2 runs on 5V and its AO pin can output up to about 5V. ESP32 pins are **not 5V tolerant**.
Here is the divider:

```
MQ-2 AO ──[10kΩ]──┬── GPIO34
                  │
                [20kΩ]
                  │
                 GND
```

Vout = 5V × 20k / (10k + 20k) ≈ **3.33V max**, which is safe for the ADC.

Notes:
- Use a 3-pin DHT11 *module*, which already has a pull-up. A bare 4-pin DHT11 needs a 4.7k–10k pull-up from DATA to 3V3.
- If your buzzer draws more than about 20 mA, drive it through an NPN transistor (for example a 2N2222 with a 1kΩ base resistor).
- All grounds must be common.

## Test procedure (one step at a time, screenshot each)

1. **Upload with nothing connected except the LED and buzzer.** At boot you should see the LED flash and hear a short beep (self test).
2. **Forced states (no sensors needed).** In the Serial Monitor (115200 baud, "Newline"), send:
   - `1`: LED slow blink, buzzer silent (WARNING)
   - `2`: LED solid, short beep every second (HAZARD)
   - `3`: LED fast blink, rapid beeps (EMERGENCY)
   - `x`: back to normal
3. **DHT11.** Connect it and check that `T=` and `H=` look reasonable for the room. Breathing gently near it should raise humidity.
4. **MQ-2.** Connect it through the divider. Wait for `MQ-2 warm-up done. Baseline = ...`. In clean air the reading should hover near the baseline.
   - If it reads **0**, the divider or AO wire is open.
   - If it reads **~4095**, the divider is missing or wired backwards. **Disconnect immediately.**
   - A brand-new MQ-2 drifts for 24–48 h. Send `c` to recalibrate after it settles.
5. **Flame sensor.** Point a phone flashlight or TV remote (IR) at it from a short distance. The module's on-board LED and `Flame=YES` should respond. If the logic is inverted, set `FLAME_ACTIVE_LOW = false`.
6. Record typical clean-air values. Adjust `MQ2_WARN_RISE` and `MQ2_HAZARD_RISE` if needed.

**Do not create real smoke, gas leaks or fire to test.** Use the forced-state commands.

## Classification rules (local, on the ESP32)

| Status    | Trigger                                                          | Output                        |
| --------- | ---------------------------------------------------------------- | ----------------------------- |
| SAFE      | all normal                                                       | LED and buzzer off            |
| WARNING   | gas ≥ baseline+400, or temp ≥ 40°C, or a sensor fault            | LED slow blink                |
| HAZARD    | gas ≥ baseline+1000, or temp ≥ 47°C, or flame                    | LED solid, beep every second  |
| EMERGENCY | flame + (gas or heat warning), or gas hazard + heat hazard       | LED fast blink, rapid beeps   |

Thresholds use hysteresis so the status doesn't flicker at a boundary. The DHT11 range is only 0–50°C, so the temperature thresholds stay below 50.
