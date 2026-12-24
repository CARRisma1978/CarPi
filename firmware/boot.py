# CarPi steering-wheel controls: Raspberry Pi Pico, CircuitPython.
# Runs once at power-up, before code.py.
#
# Copy this file to the board last: after the next restart the CIRCUITPY
# drive no longer appears. To get it back, stop code.py over USB serial
# (Ctrl+C), then: import os; os.remove("/boot.py"), and replug the board.

import storage
import supervisor
import usb_hid
import usb_midi

# The USB ID the CarPi app looks for (SparkFun Pro Micro RP2040).
supervisor.set_usb_identification(vid=0x1B4F, pid=0x0026)

# USB devices CarPi doesn't use. The USB serial link stays on.
usb_midi.disable()           # Android lists it as a sound card
usb_hid.disable()            # keyboard and mouse
storage.disable_usb_drive()  # CIRCUITPY drive
