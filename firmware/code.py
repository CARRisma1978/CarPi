# CarPi steering-wheel controls: Raspberry Pi Pico, CircuitPython.
# Streams the voltage on A0 over USB serial; the CarPi app decodes the buttons.
#
# Wiring: 2.2 kOhm from 3V3 (pin 36) to the SWC signal wire (KEY1), and
# 10 kOhm (protection) from that same join to A0 (GP26, pin 31).
# SWC ground wire to GND (pin 38).
#
# Output, about 30 times a second:
#   CARPI-SWC        identifies the board (at start and every few seconds)
#   V=1.952          volts on A0 (about 3.30 with no button pressed)

import time
import board
import analogio

adc = analogio.AnalogIn(board.A0)
ref = adc.reference_voltage or 3.3

print("CARPI-SWC")
count = 0
while True:
    total = 0
    for _ in range(8):
        total += adc.value
    volts = (total / 8) * ref / 65535
    print("V=%.3f" % volts)
    count += 1
    if count % 100 == 0:
        print("CARPI-SWC")
    time.sleep(0.03)
