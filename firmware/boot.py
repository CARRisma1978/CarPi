# CarPi steering-wheel controls: Raspberry Pi Pico, CircuitPython.
# Runs once at power-up, before code.py.
#
# Copy this file to the board last: after the next restart the CIRCUITPY
# drive no longer appears. To get it back, stop code.py over USB serial
# (Ctrl+C, then Enter) and type:
#   import os, microcontroller
#   os.rename('/boot.py', '/boot_hide.py')
#   microcontroller.reset()
# If that ever fails: hold BOOTSEL while plugging in and set the board up again.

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
