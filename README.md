# CarPi

The control app for a Raspberry Pi 4 car stereo running Android (KonstaKANG LineageOS 24,
rooted with Magisk) on a 1024 × 600 touch screen. It sits alongside
[CarPi Radio](https://github.com/CARRisma1978/CarPi-Radio) (FM/DAB) and
[CarPi BT Music](https://github.com/CARRisma1978/CarPi-BT-Music) (Bluetooth music from the phone).

![CarPi: the HW Monitor page, with the section menu on the left](docs/carpi.png)

Sections are listed down the left; the chosen section's settings are on the right
(long-press and drag to re-order the menu). One always-on "CarPi service" runs the
background parts.

## Features

| Section | What it does |
|---|---|
| Fan & Power | Settings for the CarPiHAT script (see below), live status: script, CPU temperature, fan, ignition, amp. Fan **Off / On / Auto** (Auto = by CPU temperature, with on/off temperatures, minimum run and check interval), **Test Fan** (10 s run), shutdown delay and ignition check interval. Installs, updates and starts the script itself |
| Display | **Dim** on/off (also a Quick Settings tile), two brightness levels (Level 1–10, notched sliders) for normal and dimmed, linked both ways with Android's brightness slider. Headlights on (ILLUM): dim the screen and/or switch to the dark theme, after the lights have been steady for 3 s. **Brightness only works with the Waveshare 7HP-CAPQLED screen** (see below), whose backlight is set over its USB touch connection; other screens will not respond (the dark theme still works). **Wallpaper Picker Fix** (off by default): shows the pictures missing from Android's Wallpaper and style page on a landscape screen. The script changes a copy of the picker held in memory, never the original; only for the picker in KonstaKANG LineageOS 24 build 20261118, any other is left alone. LineageOS [fixed this bug](https://github.com/LineageOS/android_packages_apps_WallpaperPicker2/commit/234eff876e7c195ba8b2c1eb2c684daa4c8273c1) on 2 December 2026, so it is expected to be gone in KonstaKANG's next LineageOS release; this switch will then be removed from CarPi |
| HW Monitor | CPU temperature, fan, per-core CPU bars, RAM and SD card, under-voltage/throttling warning. As a home-screen widget (adjustable background) and/or a floating box over every app (long-press to move). Nine bar colours. A heads-up warning if the CPU reaches 80 °C. A fan symbol in the status bar while the fan runs (can be switched off) |
| Media Player | **Volume widget** for the home screen: tap a block to set the volume, with − / + and mute, in six layouts (three horizontal, three vertical) from Android's own widget picker, or one of four one-cell icons that show the level and open a wide slider over any app (drag, tap, or − / + at the ends; position and time on screen adjustable). Volume is shown as Android's own steps, 1–25; background and bar colour adjustable. **Track pop-up**: a short pop-up card (album art, title, artist, album) on each track change while the player is not on screen, e.g. over Google Maps. Any player with a media session; Poweramp's album art is read from Poweramp itself. Position, width, duration and art on/off. CarPi Radio is left out (it shows its own station info) |
| Steering Wheel | Reads the car's resistor-ladder steering-wheel buttons through a USB board (see below): live voltage, learn each button, then a **short** and a **long** press action per button (volume, mute, play/pause, next/previous, open an app or the navigation app, switch between two apps of your choice, open the voice assistant already listening, Home, Back, Dim, answer/decline/end a call), with auto-repeat for volume |
| Calls | Hands-free calling with the phone: the phone keeps the call (its own mic and speaker), CarPi shows a call card over any app with the caller's name and big **Accept** / **Decline** / **End** buttons, and pauses the music. Needs the phone app (see below). Card width slider |
| Boot | **Faster Start-up**: a switch that quietens the kernel's start-up messages (`loglevel=1` in `/boot/cmdline.txt`; the previous file is kept as `/boot/cmdline-before-carpi.txt`). On the author's Pi the time to the boot animation went from about 45 to 30 s. **Boot animation**: LineageOS's own or a `bootanimation.zip` of your own (from the `boot-animations` folder; checked, and repacked uncompressed if needed), with a preview and a full-screen **Play on screen**. Installed as a small Magisk module (`carpi_bootanim`), so the system partition is never changed; choosing LineageOS (default) removes it. Shows from the next start-up. Four optional CarPi animations for the 1024×600 screen (shine, pulse, drive, scan) can be downloaded from the [Boot animations](https://github.com/CARRisma1978/CarPi/releases/tag/boot-animations) release. **Storage clean-up**: how often Android tidies the SD card's free space (fstrim) during a start-up, which makes that start-up about a minute longer: every 3 days (Android's default) to 3 months, or off, with a **Run Now** button. **Start-up apps**: a tick list of the apps Android starts at boot (through their boot receivers). Unticking one switches off only its boot receivers, not the app, so it still works when opened; warning lines for apps that are better left on, notes for receivers that also do other jobs and for apps with a home-screen widget (they still start for it), and when each app started at the last start-up. Saved in Export / Import settings. **Start-up sound and message**: once the amp is on, a sound, a spoken message, or both in either order. The sound is one of Android's notification sounds or a file of your own (wav, ogg, mp3); the message is read out by Android's text-to-speech (Speech Services by Google, an English (UK) voice of your choice), optionally starting with "Good morning / afternoon / evening" (left out if the clock hasn't been set by the network yet). The message is recorded in advance whenever it changes, so at start-up it plays straight away, with no wait for Speech Services. Own volume and a wait after the amp comes on |
| About | Version and device details; **Export / Import Settings** to `Download/CarPi-Settings.cfg` (plain text) |

## Hardware it was made for

| Part | Detail |
|---|---|
| Computer | Raspberry Pi 4 with a Raspberry Pi DAC+ and a **CarPiHAT** (ignition sense, lights input, two 12 V outputs, safe-shutdown latch, RTC) |
| Screen | **Waveshare 7HP-CAPQLED** (7" 1024 × 600 HDMI QLED, USB touch, USB ID 0eef:0005). CarPi sets its backlight with a command sent to its touch controller over USB (the screen accepts 10, 20 … 100 %). This is specific to this screen: with any other, the Display brightness settings have no effect |
| Amp and fan | Amp remote on the CarPiHAT's OUT0, a 12 V cooling fan on OUT1 |
| Steering wheel | Raspberry Pi Pico running CircuitPython with `firmware/code.py` and `firmware/boot.py`: the wheel's KEY1 wire goes to GP26 (A0) through a 10 kΩ protection resistor, with a 2.2 kΩ pull-up from KEY1 to 3.3 V, and its ground to GND. `boot.py` sets the USB ID the app looks for and turns off the USB functions CarPi doesn't use, including the CIRCUITPY drive, so copy it last. Also works with the **SparkFun Pro Micro RP2040** (the board first used): same wiring, to its pins A0, 3V3 and GND, and the same `code.py`; it already has the right USB ID, so `boot.py` is optional. It streams the voltage (`V=x.xxx`) over USB serial; the app does the decoding, so no reflashing is needed to learn buttons |
| Phone | For Calls: an Android phone (tested: Pixel 9 Pro, not rooted) with **CarPi Link** (module `link/` in this repo). It pairs with the Pi as a companion device, so Android lets it answer, end and switch calls to the speaker |

Root (Magisk) is needed: CarPi uses it for the backlight, the fan/power script, CPU
readings, the boot animation, Start-up apps, and to grant its own permissions.

## The CarPiHAT script

`scripts/carpihat_ign.sh` runs at boot as a Magisk `service.d` script. It watches the
ignition (pause media and switch the amp off at once, shut Android down after a delay, save
the clock to the RTC), runs the fan, reports the headlights to CarPi and keeps Wi-Fi power
saving off. It reads its settings from `/data/adb/carpi/carpi.conf` (key=value) every loop,
so changes made in the app apply within a few seconds without a restart. Missing or bad
values fall back to built-in defaults. The app ships the script and installs or updates it
from **Fan & Power**; the replaced one is kept as `/data/adb/carpihat_ign.sh.bak`.
It logs to `/data/local/tmp/carpihat_ign.log`.

## Installing

1. Download `CarPi-….apk` (for the Pi) and, for Calls, `CarPi-Link-….apk` (for the phone)
   from the [Releases](https://github.com/CARRisma1978/CarPi/releases/latest) page, or build them (below).
2. Install CarPi on the Pi and open it. Allow root when Magisk asks (Magisk → Settings →
   Superuser: "Apps and ADB", automatic response "Prompt").
3. **Fan & Power → Install Script.**
4. For Calls: install CarPi Link on the phone, allow its permissions, then **Pair with the car**
   while the Pi's Bluetooth pairing screen is open.
5. On the phone, open **Bluetooth settings → the Pi** and turn **Phone calls off**. The Pi has
   no hands-free role, so with Phone calls on the phone keeps showing *"Problem connecting.
   Turn device off and back on"*. CarPi's calls don't need it: they go over CarPi Link's own
   connection, and the call stays on the phone's speaker.

New builds install over old ones and keep their settings.

## Building from source

Every push builds both APKs with GitHub Actions (`.github/workflows/build.yml`). To build
locally you need JDK 17 and the Android SDK (34):

```
gradle :app:assembleDebug :link:assembleDebug
```

| Part | Where |
|---|---|
| CarPi (Kotlin, no AndroidX) | `app/src/main/java/io/github/carrisma1978/carpi` |
| CarPi Link (phone) | `link/` |
| CarPiHAT script (bundled into the app) | `scripts/carpihat_ign.sh` |
| Steering-wheel board firmware | `firmware/code.py`, `firmware/boot.py` |
| App icon and logo | `app/src/main/res/drawable-nodpi` |

The APKs are signed with a fixed key kept in the repository (`app/carpi-debug.keystore`),
so every build installs over the previous one.

## Licence

CarPi and CarPi Link are free software under the **GNU General Public License v3.0**
(see `LICENSE`). They come with ABSOLUTELY NO WARRANTY.

## Thank you

| Code / information | Used for |
|---|---|
| [rotdrop/waveshare-ws170120-brightness](https://github.com/rotdrop/waveshare-ws170120-brightness) | The Waveshare screen's USB backlight command |
| Material Design icons by Google (Apache-2.0) | The call buttons |
| [CircuitPython](https://circuitpython.org) by Adafruit (MIT) | The steering-wheel board |
