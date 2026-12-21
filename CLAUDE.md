# CarPi (multifunction car app): handover for Claude Code

Written 14 Dec 2026 from the claude.ai project "Pi 4 Android Car Stereo". Put this file in the root of the new **CarPi** repo so Claude Code reads it automatically.
CarPi Radio (FM/DAB, repo `CARRisma1978/CarPi-Radio`) is **finished** and is a separate app; keep it working.

---

## 1. How the user likes to work (read first)

| Topic | Preference |
|---|---|
| Presentation | Tables rather than long paragraphs. Short, direct answers |
| Hands-on tests | **One step at a time, then wait for the result.** Never run ahead |
| To-do lists | Show **only open tasks**, **plain numbers only** (no "8a"; insert by renumbering) |
| Editing | Notepad++ on Windows, files saved **LF**. PowerShell + adb from the laptop |
| Scripts | Revised `.sh` scripts are also saved to `C:\Claude\Claude outputs` |
| Hardware | Avoids intricate soldering. Multimeter: Draper DMM1A |
| Design choices | The user wants **options to choose from** before UI/visual decisions (icon, layouts) |

---

## 2. What to build

### 2.1 Overview
| Item | Value |
|---|---|
| App name | **CarPi** |
| Suggested package | `io.github.carrisma1978.carpi` |
| Style of the existing codebase | Kotlin, AGP 8.5.2, Kotlin 1.9.24, compile/target 34, minSdk 26, no AndroidX (CarPi Radio). Free to use AndroidX here if helpful |
| Signing | Use a fixed keystore in the repo (as CarPi Radio does) so updates install over each other |
| CI | GitHub Actions building the APK on every push (copy CarPi Radio's `build.yml`). **versionCode must keep rising** between local and CI builds (e.g. `100 + GITHUB_RUN_NUMBER`); CarPi Radio hit this |
| Root | **Available (Magisk).** Use it where Android blocks a normal app (see each feature). A small `su` helper (or libsu) is fine |
| Second app | **CarPi Link**: a sister app for the user's phone, a **Google Pixel 9 Pro on the stock ROM (not rooted)**, for hands-free calling (2.3) |
| Icon | **Chosen: design C "Clean badge"** (original raspberry + black car on a road line, pale pink circle, white rounded square; **not** the Raspberry Pi logo, which is a trademark). Files in `icon/`: `carpi_icon.svg` (full icon), `carpi_icon_foreground.svg` (108×108 adaptive-icon foreground, art inside the 72 dp safe zone; use a **white** background layer), `carpi_icon_512.png`, `ic_launcher_<density>.png` (48–192 px). Convert the SVGs to vector drawables for `mipmap-anydpi-v26/ic_launcher.xml` |

### 2.2 Feature 1: steering-wheel controls (SWC) config
**Goal:** test the SWC signal live and assign a function to each button.

| Item | Detail |
|---|---|
| Car side | One resistor ladder on **KEY1** + SWC GND. Measured 5 Dec (head unit unplugged): no button 10.03 kΩ; Mode 3.74 k; Ch+ 1.70 k; Ch− 0.78 k; Vol+ 0.34 k; Vol− 0.10 k |
| Interface | **SparkFun Pro Micro RP2040**, KEY1 → ADC pin with a **2.2 kΩ pull-up to 3.3V**; SWC GND → RP2040 GND. Expected ≈ none 2.70 V, Mode 2.08, Ch+ 1.44, Ch− 0.86, Vol+ 0.44, Vol− 0.14 V (≥ 0.3 V apart). Wires pass through a 4-way disconnect block (way 3 SWC GND, way 4 KEY1; ways 1–2 are the 12V fan, so keep KEY1 away from them) |
| Recommended design | RP2040 firmware streams **raw ADC readings over USB CDC serial** (e.g. `V=2.08\n` at 20–50 Hz, plus a version line). The **CarPi app does the decoding**, so the user can test and learn buttons in the app with no reflashing. Access the RP2040 with Android `UsbManager` + a USB-serial library (device filter on the RP2040 VID/PID so permission is granted automatically). Note: the GPS is also a CDC device (`/dev/ttyACM0`), so match by VID/PID, never by tty number |
| Alternative | RP2040 acting as a USB HID media keyboard (simpler, but mappings are fixed in firmware). Only if serial proves troublesome |
| App screens | **Live test**: big voltage readout + which button is detected. **Learn**: "press and hold Vol+" → store a voltage window. **Assign**: per button, separate **short press** and **long press** actions |
| Actions to offer | Volume up/down (AudioManager), mute, play/pause, next/previous (`AudioManager.dispatchMediaKeyEvent`, no root needed), next/previous **CarPi Radio preset**, launch an app (Maps, Poweramp, CarPi Radio…), Home, Back, answer/decline a call (via 2.3), toggle screen dim (2.4). Home/Back via root `input keyevent` |
| Robustness | Debounce (~50 ms), hysteresis on the windows, long-press threshold (~600 ms) and auto-repeat for volume. Ignore readings while ignition is off |
| Bonus | The RP2040 has spare ADC pins: a **car battery voltage** sense for 2.8 can share it |

### 2.3 Feature 2: hands-free calling (phone companion)
**Background:** LineageOS on the Pi cannot act as a Bluetooth hands-free car kit (that route was investigated and closed). The workaround is a pair of apps.

| Part | Detail |
|---|---|
| CarPi Link (phone) | Detects an incoming call, looks up the **contact name**, sends `RINGING name number` to the Pi. On command: **accept** (`TelecomManager.acceptRingingCall`, permission ANSWER_PHONE_CALLS) and turn on **speakerphone**, or **decline** (`TelecomManager.endCall`). Also sends `CALL_ACTIVE` / `CALL_ENDED` |
| Link | **Bluetooth** between the two apps (BLE GATT or classic RFCOMM, the app's choice). Auto-reconnect when the phone comes into range. Wi-Fi hotspot/LAN is a possible fallback |
| CarPi (Pi) | Shows a heads-up notification/overlay: **contact name**, number, **Accept** and **Decline** buttons. During the call: duration + **End call**. Takes **transient audio focus** so Poweramp/CarPi Radio pause, and resumes them after |
| SWC link | Allow "answer"/"decline/end" to be assigned to steering-wheel buttons |
| Known risks | Forcing **speakerphone** from a non-dialer app is restricted on newer Android versions (`setSpeakerphoneOn` / `setCommunicationDevice` may be ignored). Test early on the user's phone. Fallbacks: make CarPi Link an `InCallService` (it would need to be the default dialer, or use a companion-device role), or the user taps speaker on the phone. Phone-side permissions: READ_PHONE_STATE, READ_CALL_LOG/READ_CONTACTS, ANSWER_PHONE_CALLS, Bluetooth. Battery optimisation must be off for CarPi Link |
| Phone | **Google Pixel 9 Pro, stock ROM, not rooted**: everything on the phone side must work with normal app permissions (sideloaded APK is fine). Pixel specifics to check early: speakerphone switching from a non-dialer app on its current Android version; Bluetooth background limits (use a foreground service + companion-device pairing via `CompanionDeviceManager` to keep the link alive); exempt CarPi Link from battery optimisation |

### 2.4 Feature 3: screen dim toggle (Quick Settings tile)
| Item | Detail |
|---|---|
| UI | A **Quick Settings tile** (`TileService`), the tiles shown when you pull down from the top of the screen, labelled "Dim" with on/off state. Also a switch in the app |
| Hardware brightness | **Not established.** The Waveshare 7HP-CAPQLED's touch controller (USB 0eef:0005, "WaveShare WS170120", at `/sys/bus/usb/devices/1-1.3`) exposes a **vendor HID channel**: usage page 0xFF00, report ID 4, 63-byte input + 63-byte output reports, probably its USB backlight control (a Rev4.1 feature). The command format is unknown: get it from Waveshare's Pi tool (Bookworm `Raspios-bookworm-7HP-Backlight.zip` / `7H_Backlight`; Bullseye `Brightness-HDMI.zip`), then send via `/dev/hidrawN` as root. **Try this first**, with one safe test step at a time with the user |
| Software fallbacks | (a) Android **Extra dim** (`Settings.Secure reduce_bright_colors_activated` + `reduce_bright_colors_level`, needs WRITE_SECURE_SETTINGS via `pm grant` or root). (b) A full-screen **dark overlay** (`TYPE_APPLICATION_OVERLAY`, not touchable, adjustable %; needs "Display over other apps"). (c) Optionally also switch the system dark theme (`cmd uimode night yes/no`) |
| Level | User-adjustable dim level (e.g. 20–80%) |

### 2.5 Feature 4: illumination (headlights on) actions
The CarPiHAT's **ILLUM** input (GPIO sysfs 525) goes high with the headlights. The CarPiHAT script already does an "RTC + ILLUM night mode" (from 30 Nov): **read `carpihat_ign.sh` to see exactly what it does** and move that logic into the app/config so there's one owner.

Options the user can tick (any combination), each reversed when the lights go off:
| Option | Notes |
|---|---|
| Screen dim (2.4) | The main one |
| System dark theme | `cmd uimode night yes` (root); Google Maps and most apps follow it |
| Dim level for night | Separate dim % for night |
| Hardware backlight level | If 2.4 finds the HID command |
| Lower media volume a little | Optional, e.g. −10%, restored at day |
| CarPi Radio / widget night colours | Via a broadcast that the other apps/widgets listen for |
| Delay / debounce | Only switch after ILLUM is steady for ~3 s (flashing the lights shouldn't flip the theme) |
| Manual override | The Quick Settings tile wins until the next ILLUM change |

### 2.6 Feature 5 + 6: fan and power settings (replace editing the .sh)
**Before CarPi:** everything was hard-coded in the Magisk boot script `/data/adb/service.d/carpihat_ign.sh`: `DELAY=10` (seconds of ignition off before shutdown), `POLL=2` (seconds between ignition checks), fan **on 50 °C**, **off 40 °C**, **minimum run 120 s**, **fan check every 15 s**. GPIO sysfs = 512 + BCM: IGN 524, ILLUM 525, OUT0 539 (amp remote), OUT1 534 (fan). Log `/data/local/tmp/carpihat_ign.log`. A new script version needs a **full restart** to take effect.

**Recommended:** don't let the app rewrite the script. The script (now `scripts/carpihat_ign.sh`, bundled in the app) reads a plain config file (key=value, LF), e.g. `/data/adb/carpi/carpi.conf`:
```
DELAY=10
POLL=2
FAN_ON=50
FAN_OFF=40
FAN_MIN_RUN=120
FAN_CHECK=15
```
- The script re-reads the file every loop (or on a signal), so changes apply **without a restart**.
- The CarPi app edits the file via root (write temp + `mv`, keep a `.bak`), validates values (FAN_OFF < FAN_ON, sensible ranges, DELAY ≥ 5), and shows the current values + live CPU temperature + fan state.
- Keep defaults in the script if the file is missing or a value is bad.
- A copy of `carpihat_ign.sh` is kept in `C:\Claude\Claude outputs`. Test changes on the bench **one step at a time** (ignition off/on with the bench test lead toggle).
- The app installs/updates/starts the script itself (Fan & power: "Install script" / "Update script" / "Start script"), comparing the installed file with the bundled one by md5. Backup of the replaced script: `/data/adb/carpihat_ign.sh.bak`.
- **User preference: never show script version numbers** (no "v8"/"v9") in the app, the script, its log or file names; just "installed / running / update ready".

### 2.7 Feature 7: HW monitor widget
| Item | Detail |
|---|---|
| Form | Home-screen widget with a **semi-transparent background** (alpha adjustable), updated every 2–5 s by a foreground service while the screen is on. (Optionally also a floating overlay mode) |
| CPU temperature | `/sys/class/thermal/thermal_zone0/temp` |
| CPU usage, all 4 cores | `/proc/stat` deltas. Normal apps can't read `/proc/stat` on modern Android, so use root |
| Throttling | `vcgencmd get_throttled` (root) as a warning icon (under-voltage matters in a car) |
| RAM | `ActivityManager.MemoryInfo` |
| Storage | Internal (SD card) and the 128 GB USB music stick (`StatFs`) |
| Fan | On/off state from OUT1 |
| Car battery voltage | **No sensor yet.** Suggested: the RP2040 from 2.2 reads it through a voltage divider (e.g. 100 kΩ / 22 kΩ, ~2.6 V at 14.4 V, plus a small fuse and a protective clamp). Would need a +12V feed to the RP2040 area. **Ask the user before adding hardware** |
| Current (amps) | Needs a current sensor (e.g. INA219/INA226 with a shunt on the Pi feed). Optional, later |

### 2.8 Feature 8: Poweramp track toast
| Item | Detail |
|---|---|
| Behaviour | When Poweramp is playing but **not in the foreground** (e.g. Google Maps is), show a brief popup on track change: **title, artist, album art**. Toggle on/off in the app |
| Track data | Preferred: `NotificationListenerService` + `MediaSessionManager.getActiveSessions` → `MediaController.Callback.onMetadataChanged` (title, artist, art bitmap). Alternative: Poweramp's own broadcasts (`com.maxmpz.audioplayer.TRACK_CHANGED`, album art API) |
| Popup | Custom-view toasts from the background are blocked on Android 11+, so use a small **overlay card** styled like a toast (`TYPE_APPLICATION_OVERLAY`), auto-hide after ~4 s, not touchable |
| Foreground check | Skip when Poweramp is in front: `UsageStatsManager` (PACKAGE_USAGE_STATS, grant via adb) or root `dumpsys activity` |
| Options | Position (top/bottom), duration, show art on/off |

### 2.9 Feature 9: start-up sound
| Item | Detail |
|---|---|
| Behaviour | Play a chosen sound when the CarPi boots |
| Picker | Android notification sounds (`RingtoneManager`, TYPE_NOTIFICATION, also allow alarm/ringtone types), plus an option to pick a custom `.wav/.ogg/.mp3` file. Preview button |
| Trigger | `BOOT_COMPLETED` receiver (or `LOCKED_BOOT_COMPLETED`, direct boot aware) → foreground service plays it with `USAGE_MEDIA`, then stops |
| Catch | The amp only turns on when the script switches **OUT0** (amp remote). Make sure the sound plays **after** OUT0 is on (check its state or wait a moment), and through the **DAC+**. Volume setting for the sound |
| Note | The RetroPie equivalent was `autostart.sh`; on Android the app's boot receiver does this job |

### 2.10 Feature 10: Bluetooth music (phone → car speakers)
Added by the user on 14 Dec 2026. Replaces the **BT Music** app on the old Xtrons head unit.

| Item | Detail |
|---|---|
| Behaviour | Stream music from the phone (e.g. YouTube Music on the Pixel 9 Pro) over Bluetooth to the Pi, so it plays through the DAC+ and the car speakers |
| Bluetooth role | The Pi must act as an **A2DP sink** (receiver), with **AVRCP controller** for track info and controls. Android ships with these roles **off** (phones are sources). This is a different profile from hands-free calling (HFP), which was ruled out in 2.3, so it may still work. **Check first** on KonstaKANG LineageOS 24: whether the A2DP sink profile can be enabled (Bluetooth sysprop/overlay, via root or a KonstaKANG setting), then pair the Pixel and test audio. One safe step at a time |
| App screen | "BT music" section: connected phone, **title, artist, album art**, play/pause, next/previous (AVRCP), connect/disconnect |
| Audio focus | Pause Poweramp/CarPi Radio when BT music starts, and the other way round |
| SWC link | Play/pause/next/previous from the steering wheel should control the phone when BT music is the active source |
| Coexistence | Must work alongside the CarPi Link connection (2.3) to the same phone |
| Fallback | If the Pi cannot be an A2DP sink: a small USB Bluetooth audio receiver into the audio path, or casting over Wi-Fi. **Ask the user before adding hardware** |

### 2.11 App structure suggestion
**Chosen layout (14 Dec): C, side menu + panel**: sections listed down the left, the chosen section's settings on the right. Sections: Steering wheel · Calls · Display · Fan & power · HW monitor · Media player · Start-up sound · BT music (to add) · About. One persistent foreground service ("CarPi service") that owns: RP2040 serial, the Bluetooth link to CarPi Link, BT music, the ILLUM watcher, the widget updates and the Poweramp listener.

### 2.12 Suggested build order (agreed with the user, 14 Dec 2026)
1. Skeleton app, CI, icon, settings storage, root helper. **Done** (commit d4eedd6; tested on the Pi 15 Dec: app runs, root granted). Note: Magisk first rejected CarPi's su request with no prompt (`su: request rejected`); the user fixed it in Magisk → Settings → Superuser (access "Apps and ADB", automatic response "Prompt"). Check there first if a new app's root request is refused.
2. Fan & power settings + settings-file script (no new hardware needed). **Done**, bench-tested 15 Dec (settings change applied live, fan on/off, ignition off/on cancel, full shutdown + RTC save + reboot). Root helper keeps one `su` shell open (avoids a Magisk toast per call). Then the app was made to install/update/start the script itself (Update tested on the Pi 15 Dec), and an Amp (OUT0) status was added. The pre-CarPi script backup (`/data/adb/carpihat_ign_v8.sh.bak`) was deleted 18 Dec at the user's request; the app's own backup `/data/adb/carpihat_ign.sh.bak` remains. Note: Magisk runs service.d scripts with `busybox sh`, not mksh.
3. Screen dim tile. Extra dim is **not available** on the Pi (no color transform). User chose **USB backlight first**: protocol from rotdrop/waveshare-ws170120-brightness, one 38-byte write to the hidraw node of 0eef:0005, `04 aa 01 00 00 00 PP 00…` (PP 0–100 %, no read-back). Tested 15 Dec at 50/10/100 % (10 % still readable). Built: `display/Backlight.kt`, Dim QS tile, Display & night panel (dim on/off, dim level 10–90, normal 20–100), boot receiver re-applies brightness. Also: Amp cell moved after Ignition; left menu re-ordered by long-press drag and drop (saved in Prefs). **Done**, tested 15 Dec: Amp position, menu drag + order kept after reopen, dim switch and +/- live, Dim tile add + toggle. Boot receiver: delivered ~5 s after boot and works when re-sent (log "brightness set to 10 % at boot"); the user did not see the change at boot (Normal was 100 %, the same as the screen's level). **Confirmed 18 Dec:** screen set directly to 100 %, CarPi Normal 0 %, bench power-cycle → screen came up dim, so the boot receiver sets it. (The logcat main buffer is only 256 KiB and is overwritten within ~2 min of boot, so boot log lines are often gone.)
   **Brightness slider link** (user request 15 Dec, option "slider follows Dim"): Android's slider still stores its position (`cmd display get-brightness --unit percentage` / `set-brightness N --unit percentage`). The new always-on `CarPiService` (foreground, specialUse) watches `Settings.System.SCREEN_BRIGHTNESS`; slider 0–100 % = backlight 10–100 % and sets the active level (dim level while dimmed); Dim on/off and level changes move the slider. Both levels now 10–100 %. **Tested 15 Dec**: slider changes brightness, follows Dim on/off, slider while dimmed sets the dim level. The service also restarts after an app update (MY_PACKAGE_REPLACED).
4. Illumination actions. User chose **dim the screen** + **dark theme** (no volume; CarPi Radio night colours dropped by the user), night uses the **same Dim level**. Design: the script reads ILLUM and, after **3 s steady** (`ILLUM_STEADY`), runs `am broadcast -a io.github.carrisma1978.carpi.action.LIGHTS --ez on true|false -n …/.night.LightsReceiver` (receiver protected by WRITE_SECURE_SETTINGS, which root has); without the app installed it falls back to `cmd uimode night`. App: `night/NightMode.kt` applies/undoes each ticked action; options under **Display** (section renamed from "Display & night", user request). **Done**, bench-tested 15 Dec with a jumper from 12 V to ILLUM: lights on → dim + dark theme, lights off → both undone; every logged on/off lasted over 3 s.
   Note: the RTC has no battery, so after the bench PSU is switched off the clock starts from an old date (log showed 2026-11-18) until network time arrives. Not a problem (user, 15 Dec): in the car the 12V CONST feed keeps power on.
5. HW monitor widget. User chose **layout C (bars)**: temp + fan + ⚠ on top, bars for 4 cores, RAM, SD card. **No USB stick** row (user request). Plus a **floating overlay** (not touchable, corner choice). Code in `monitor/`: `HwStats` (one root read: /proc/stat cpu0–3 deltas, thermal_zone0, fan gpio534, `vcgencmd get_throttled` at /vendor/bin), `HwView` (fills `layout/hw_monitor.xml` as RemoteViews or a real view), `HwWidget`, `HwOverlay` (grants SYSTEM_ALERT_WINDOW itself via root `appops`), `HwMonitor` (loop in CarPiService every 2–5 s, only while the screen is on and the widget/overlay/panel is showing). Panel: live preview, "since start-up" throttle line, interval, background opacity, add widget, overlay on/off + corner. **Done**, tested 15 Dec: panel bars live, widget added and updating, overlay over Google Maps with taps passing through.
   Tweaks (user request 15 Dec): **bar colour** choice (9 swatches; applies to panel, widget, overlay; widget tint needs API 31+). Overlay **moved by long-press + drag** (user's choice; taps on the box itself no longer reach the app underneath), position saved; the corner option was removed. **Tested 15 Dec**: colour changes in all three, overlay moves and keeps its place after reopening.
6. Media player popup (was "Poweramp popup"; section renamed **Media player**, user request). Uses **media sessions** (any player, not Poweramp's own intents): `media/MediaListener` (NotificationListenerService, needed for `getActiveSessions`), `MediaWatcher` (track change → popup unless the player is in front, via UsageStats ACTIVITY_RESUMED), `TrackPopup`. User chose **card layout A** (art left, title/artist/album right, 380 dp) and position **near top / centre / near bottom**, always centred left-right. Panel: now playing, "Allow access" (root: `cmd notification allow_listener`, appops GET_USAGE_STATS + SYSTEM_ALERT_WINDOW), popup on/off, player (Any or one app), position, 2–10 s, album art on/off, test popup. Also widget fixes in this build: minResizeHeight 200 dp (rows no longer cut off), minResizeWidth 110 dp (can be narrowed to the overlay's size); the widget logs its size (tag CarPiHw). **Done**, tested 15 Dec: widget size limits OK, access granted from the app, popup over Maps/home on a Poweramp track change and not while Poweramp is in front, position and art settings work.
   Album art: **Poweramp puts no art in its media session**. CarPi checks the session bitmaps/URIs first; for Poweramp it reads the sticky `com.maxmpz.audioplayer.TRACK_CHANGED` (bundle "track", key `realId`, title must match) and opens `content://com.maxmpz.audioplayer.aa/files/<realId>` (a pipe: read the bytes once, then decode). Tested 15 Dec: art shows. The USB stick (public volume 0000-0000) is **not** in MediaStore, so MediaStore can't be used for art. Also added: popup **width slider** 35–95 % of the screen in 5 % steps (shows a test popup on release). Tested 15 Dec.
7. Start-up sound. Built 15 Dec: `startup/StartupSound.kt`, `panels/StartupSoundPanel.kt`. User chose **CarPi's own list** of Android's notification / alarm / ringtone sounds (tap to hear, OK to choose) plus "Choose a file…" (wav/ogg/mp3, persisted URI), and **its own volume** (5–100 %, the media volume is set for the sound and put back). BootReceiver → waits (root `cat` of OUT0, gpio539) up to 60 s for the amp, then a set wait (0–10 s, default 2), then plays as media. Panel shows "Last played at start-up". **Tested 15 Dec (done):** list sounds preview, volume restored after, real start-up from the bench toggle: log "amp on after 3s", played 2 s later. **Own file (18 Dec):** a file picked from Downloads played in the panel but **not at start-up**: "setDataSource failed" (Android's Downloads/documents provider isn't ready ~50 s after boot, though its sounds' media store is). Fixed: the chosen file is now **copied into CarPi's own storage** (`files/startup/startup_sound.<ext>`, max 20 MB) and played from there. The panel also shows a **Result:** line (started / played to the end / error), since boot log lines are overwritten within ~2 min. Tested 18 Dec with `C:\Claude\Test.mp3`: played at a bench start-up, "played to the end". Also in this build: About page rewritten like CarPi Radio's (created by, version, designed for, this device incl. steering-wheel board and phone, thank you, source code; no licence, as the repo is private with none). About page checked by the user 15 Dec.
8. SWC. Bench set-up 15 Dec: bare Pro Micro RP2040 (no headers), 2.2 kΩ 3V3→A0, SWC wire to A0, other to GND. Test SWC (5 buttons: VOL paddle, MODE, ▲▼ paddle) measured: none open, MODE 3.18k, ▲ 1.69k, ▼ 0.85k, VOL 0.39k / ~0. Firmware: **CircuitPython 11.0.0** + `firmware/code.py` (streams `V=x.xxx` ~30 Hz from A0, `CARPI-SWC` id line). USB 1B4F:0026 (laptop COM3). Bench volts: none 3.30, MODE 1.97, ▲ 0.94, ▼ 1.45, VOL 0.57 / 0.02. App: `swc/` SwcSerial (CDC ACM via UsbManager, DTR set), SwcEngine (nearest learned level ±0.15 V, 2 readings to count, short on release, long at 600 ms, REPEAT option), SwcActions (volume, mute, media keys, open app and Home/Back via root, dim), SwcPanel layout **A (one list)**, chosen by the user. USB_DEVICE_ATTACHED filter on MainActivity for lasting permission. CircuitPython also shows a CIRCUITPY drive, but Android showed no message for it, so it is left as is. Added (user request): action **Open navigation app**, app chosen in the panel from apps handling `geo:` links (default Google Maps); "MODE" renamed **Mode**. **Done on the bench**, tested 15 Dec on the Pi: connected with "Always" permission, all six levels learned, short/long/repeat actions, unplug/replug reconnects by itself, long-press Mode opens Maps. Actions are **not run while CarPi is on screen** (user request; learning used to trigger them); the panel shows "(not run while CarPi is open)". Tested 15 Dec. **Still to do in the car:** wire through the 4-way block (way 3 GND, way 4 KEY1) and re-learn every level there (no-button ≈ 2.70 V with the Honda's 10 k).
9. Hands-free calling + CarPi Link (Pixel 9 Pro, stock). **Agreed 15 Dec:** the phone keeps the call (its own mic + speakerphone); the Pi is the screen and remote. CarPi Link lives in this repo as module `link/` (package `io.github.carrisma1978.carpilink`, same keystore, CI uploads both APKs). **Later the phone code is also to be built into the user's app repo `CARRisma1978/Adams-Pixel-App`, while CarPi Link stays a standalone app too.** Link: classic Bluetooth RFCOMM, the Pi listens in CarPiService, the phone connects; text lines `HELLO`, `RINGING name number`, `ACTIVE`, `ENDED`, `ACCEPT`, `DECLINE`, `END`, ping. Pi call card: **layout B** (centred card, big round green/red buttons) over any app, transient audio focus. SWC: offer **both** separate Answer + Decline/end and one combined Answer/end action. Phone: **Plan A** companion `InCallService` (Android binds it when the "manage ongoing calls" app-op is allowed, via companion pairing with the watch profile or `appops set` over adb), which can answer and set the speaker route; **Plan B** PHONE_STATE receiver + `TelecomManager.acceptRingingCall` + `setCommunicationDevice` for speaker. Risk test 1 (test build with notification buttons in place of the Pi): which plan works on the Pixel. **Passed 15 Dec with Plan A**: companion pairing (watch profile) with the Pi from CarPi Link set "manage ongoing calls" to ALLOWED with no adb; on a real call Android bound CallService, the contact name showed, Accept answered, the route went to **speaker** by itself, End call hung up. Note: PHONE_STATE arrives just before CallService is bound, so the fallback also reported the ring; the real build must prefer the companion call and not double up.
   **Built and tested 15 Dec (done):** phone `LinkService` (foreground, connectedDevice; RFCOMM client to the companion-paired car, retries every 10 s; starts at boot/update and on a call; battery "unrestricted" button), CarPi `calls/CallLink` (RFCOMM server in CarPiService, UUID 6c1f3b2e-8a4d-4c55-9b1e-2f0a7c3d5e91, BLUETOOTH_CONNECT granted with root, ping every 20 s, transient audio focus), `calls/CallCard` (layout B, 440 dp, timer), `panels/CallsPanel` (status, card switch, test card), SWC actions Answer / Decline-end / Answer-end. Tested: link connects by itself, incoming card with name, Poweramp pauses and resumes, Accept from the Pi answers on speaker, End call, Decline, SWC Answer/end both ways, outgoing call card (Calling… → timer → End). Speaker is switched on for calls answered from the Pi. **Outgoing calls (Adams-Pixel-App 1.8, 18 Dec, tested):** a "Speaker for outgoing calls" switch on the CarPi calls page (on by default, pref `carpi_speaker_outgoing`) puts calls made on the phone on speaker while the car link is connected; off = earpiece. The same switch was added to the standalone CarPi Link (`link/`, pref "carpilink"/`speaker_outgoing`) to keep the two in step: built only, not phone-tested (CarPi Link isn't installed on the Pixel). **Adams-Pixel-App 1.7 (15 Dec, tested):** the same phone code is built into `CARRisma1978/Adams-Pixel-App` (clone at `C:\Claude\Adams-Pixel-App`) as the "CarPi calls" feature: `CarPiCalls.kt` (CarCalls, CarCallService, CarLinkService, CarPhoneStateReceiver), `CarPiScreens.kt` (page: switch, status, pair with the car, permissions, recent activity), menu row with the PhoneInTalk icon. **Keep it in step with `link/`** (same protocol and UUID). That app targets SDK 28 on purpose, and companion pairing still gave "Answering: Full". Signed with this laptop's **debug key** (the user's release key wasn't found; the user chose this and reinstalled from scratch). **One app at a time:** CarPi Link was uninstalled from the Pixel; Adams-Pixel-App warns if it is installed. Tested: pairing, Full answering, link connected, Accept on speaker, End, Decline.
   Also in this build: HW monitor colour swatches moved under their label (the row was too wide: blue was cut off, purple and grey were hidden).
10. Bluetooth music (A2DP sink, 2.10). **User chose (15 Dec) a separate app in a new repo** ("CarPi BT Music" or "CarPi Bluetooth Music", name to confirm). **Checked 15 Dec:** KonstaKANG already has `bluetooth.profile.a2dp.sink.enabled` and `avrcp.controller.enabled` = true; the stack registers the A2DP **sink** SDP record (source handle 0), A2dpSinkService + AvrcpControllerService run, and com.android.bluetooth's media browser service ("AvrcpControllerService/A2dpSinkService") carries track info and controls. Pixel: Raspberry Pi 4 → Media audio on; after toggling it the link connected and music played through the DAC+. The phone's volume drives the Pi's (absolute volume). **Brief pauses** were caused by Wi-Fi on 2.4 GHz (Pixel hotspot) sharing the Pi's radio chip: they stopped with the Pi's Wi-Fi off. Fix: 5 GHz Wi-Fi (the home network's 5 GHz band; Pixel hotspot: turn off "Extend compatibility"). The Pi's media volume was found at 1/25 after a restart at 22:51 (cause unknown).
   **App:** "CarPi BT Music", private repo `CARRisma1978/CarPi-BT-Music` (clone `C:\Claude\CarPi-BT-Music`), package `io.github.carrisma1978.carpibtmusic`, same keystore and CI as CarPi. **Layout A** (user's choice): art left 400 dp; title/artist/album, progress (display only, AVRCP can't seek), previous/play-pause/next on the right; top bar with phone + Connect/Disconnect. `BtMusic.kt` connects a MediaBrowser to com.android.bluetooth's media browser service and watches the A2DP sink profile (profile 11) for the phone. Connect/Disconnect tries the hidden `connect`/`disconnect` by reflection and, if Android refuses (likely: needs BLUETOOTH_PRIVILEGED), tells the user to use the phone's Media audio switch. **Tested 15 Dec:** phone name in the top bar, title/artist/album, progress and previous/play-pause/next all work. Disconnect is refused by Android, so the Connect/Disconnect button was **removed 18 Dec** (user's choice, code review): the top bar shows the phone only; connect from the phone's Media audio switch. **No album art**: the Pixel doesn't offer AVRCP cover art (`coverArtwork=false`), so the app icon shows instead. The Pixel already has AVRCP 1.6 set and still offers no art. **User chose (16 Dec) a spectrum analyser** in the art space: `SpectrumView.kt`, Android Visualizer on session 0 (RECORD_AUDIO pop-up), 24 bands 50 Hz–16 kHz, **all four styles** (classic bars, LED segments, mirrored, smooth line), tap to cycle, choice saved; real album art joins the cycle only if a phone sends some. Tested 16 Dec: bars follow the music, all four styles cycle. (Other art ideas not chosen: art sent by Adam's Pixel App over the call link; online lookup.) **Audio focus works with no new code** (tested 16 Dec): the Bluetooth app's A2dpSinkStreamHandler takes focus when the phone plays and pauses the phone (AVRCP) when it loses focus; Poweramp and CarPi Radio both pause for the phone and take over from it. **SWC controls the phone's music with no new code** (tested 16 Dec with the bench board: Mode play/pause, ▲ next, ▼ previous, volume; the media keys reach the Bluetooth media session when it is the active player). Step 10 **done**. Pixel hotspot band: set to "2.4 and 5 GHz" (the Pi 4 has no 6 GHz); **checked 18 Dec: the Pi joins the Pixel hotspot on 5 GHz** (Pi's Wi-Fi details), so no 2.4 GHz clash with Bluetooth music in the car. BT music tested the same day with the Pi on the hotspot (5 GHz): no pauses. BLUETOOTH_CONNECT ("Nearby devices"): the app now asks with Android's own pop-up on first start (no root at all); tested on a fresh install 15 Dec. Icon: user chose **design B "Raspberry notes"** (raspberry + black double note on the pale pink circle), shown in the launcher and the app. Position not yet agreed with the user; it could move earlier, as it needs no new hardware.
11. (Hide menu items: dropped by the user, 15 Dec.)
12. **To do, added by the user 17 Dec:**
   - CarPi BT Music: an **About page** in the same format as CarPi Radio's and CarPi's. **Done 17 Dec** (ⓘ in the top bar opens `AboutActivity`), checked by the user.
   - CarPi BT Music: **long-press** the spectrum analyser → **colour picker** for the graph colour. **Done 17 Dec**: user chose picker A (CarPi's nine HW monitor colours, tap one and it closes); LED segments follow the colour too (darker at the bottom). Checked by the user.
   - Pixel "Problem connecting. Turn device off and back on" when connecting to the Pi: caused by **Phone calls** (HFP) on the Pi's device page (the Pi has no hands-free role). Fixed 17 Dec by turning Phone calls **off** on the Pixel (Internet access and SIM access were already off). CarPi's call card doesn't use HFP (it uses the RFCOMM link), so it should be unaffected: confirm on the next real call.
   - CarPi → Calls: **width slider** for the incoming call card, same limits as the Media player popup slider (35–95 % of the screen, 5 % steps). **Done 17 Dec** (`Prefs.callCardWidth`, default 45 % ≈ the old 440 dp; test card shown on release). Tested.
   - CarPi → About: **Import / Export settings** buttons at the bottom, as in CarPi Radio; exports to `CarPi-Settings.cfg` in Downloads. **Done 17 Dec**: `SettingsFile.kt`, plain text, one setting per line: `conf.KEY=value` (Fan & power, carpi.conf via root) and `type.key=value` for every app setting (i/l/f/b/s/set). Import applies them, saves carpi.conf, then recreates the activity. Tested: export wrote the file, import restored a changed card width.
   - Call card checked on a real call 17 Dec with Phone calls off on the Pixel: card at the set width, Accept on speaker, End call all worked.
   - HW monitor: per-core bars dipped briefly between updates in the **widget** (user's video PXL_20261217_160459791.mp4), cleared by opening the app's panel. **Fixed 17 Dec**: `HwMonitor.refreshNow()` called from another thread while a tick ran could start a second reading loop; two loops read /proc/stat out of step (every other reading covered a short gap). refreshNow now runs on the monitor's own thread. Tested with 20 rapid widget updates: fast updates during the burst, then back to the normal single rate.
   - **Added by the user 18 Dec, done and tested 18 Dec:**
     - Brightness to 0 %: trial showed the screen's lowest level **is 10 %** (backlight 0 = fully off, 1–9 = treated as invalid → full brightness).
     - **The screen only accepts multiples of 10** (found 18 Dec after the user saw uneven steps: 20 dark, 25 full brightness): its ten real levels are 10, 20 … 100; any other value gives full brightness. `Backlight.snap()` now rounds every level to the nearest 10 (panel, Dim, Android slider, boot). User chose **Level 1–10** on the Display panel, shown as **notched sliders** (no more −/+ buttons); `Dimmer.step/fromStep`. Tested 18 Dec: every level step brighter, Android's slider steps evenly and the Normal slider follows.
     - Fan & power: **Off / On / Auto** buttons below the status row (`FAN_MODE` 0/1/2 in carpi.conf, saved as soon as tapped; Auto-only settings greyed out in Off/On). Off is **truly off** (user's choice). Switching to Auto starts fresh (fan off, temperature checked at once).
     - **Test fan** button: app creates `/data/adb/carpi/fan_test`; the script runs the fan 10 s whatever the mode, then puts it back. Toast "Fan running for 10 seconds" ("Fan is already running" if on).
     - **Repos made public 18 Dec** (CarPi and CarPi-BT-Music, user's request): README with one screenshot each (`docs/`). Home network details moved to the gitignored `CLAUDE.local.md` (read by Claude Code locally); CarPi's history was squashed into one commit first (user's choice), the old history kept only in the local branch `private-history`. **Never commit network names, IPs or key names to this repo.** About pages no longer say "(private)". BT Music hides a file extension at the end of a title (the Pixel's player sends file names). Both are **GPL-3.0** (user's choice, as CarPi Radio: LICENSE, README and About page). **First releases 18 Dec:** CarPi v0.1.65 (CarPi + CarPi Link APKs) and CarPi BT Music v0.1.10, published by running the build workflow with `release=true` (`gh api -X POST repos/CARRisma1978/<repo>/actions/workflows/build.yml/dispatches -f ref=main -F 'inputs[release]=true'`). Releases need the user's OK each time.
     - **Hot CPU warning** (user's idea instead of an override in Off): `monitor/HotWarning.kt` in CarPiService, heads-up notification at 80 °C, cleared below 75 °C; in Off mode it says to switch to Auto/On.
   - **Boot page (user request 19 Dec, tested 19 Dec):** "Start-up sound" renamed **Boot** (section id still `startup_sound`); the sound list is **notification sounds only** ("Choose a file…" kept). **Boot animation** at the top (user's choices: list + file, Magisk module, both previews). `startup/BootAnimation.kt`: writes Magisk module `/data/adb/modules/carpi_bootanim` with only `system/product/media/bootanimation.zip` (`/product` → `/system/product` on this ROM). **Don't put a bootanimation-dark.zip link in the module**: it made Magisk rebuild the whole media folder (292 mounts); with the one file it is a single bind mount, and LineageOS's own dark link still points to it. Choice id in `$MODULE/carpi_choice`; LineageOS (default) = `touch $MODULE/remove` (Magisk deletes it at the next start-up). Files are checked (desc.txt, part folders with pictures) and repacked STORED if compressed; kept as `files/bootanim/custom.zip`. A copy of LineageOS's own (`files/bootanim/lineageos.zip`, 1080×360 60 fps) is taken while nothing is mounted over it. "Choose a file…" opens `/sdcard/boot-animations` (made if missing). `BootAnimView`: in-page preview, box = whole screen (1024×600), animation at its real size, grey border. **Play on screen**: bind-mounts the file over `/product/media/bootanimation.zip` in init's namespace (`nsenter -t 1 -m`), `setprop service.bootanim.exit 0` + `ctl.start bootanim`, then after 10 s exit/stop/umount in a background shell. Tested: preview, Play on screen (LineageOS and a test file), file picked + repacked, shown at start-up, back to LineageOS at start-up with the module removed. **Preview before use** (user request 19 Dec, tested): picking from the list or a new file only previews it ("Preview: … (not chosen yet)") with **Use this animation** / **Cancel**; a new file is kept as "your file" only on Use this (pending copy in cacheDir); Play on screen plays what is in the preview. **CarPi animations (19 Dec):** the user made `CarPi-boot-animation.zip` (outline Prelude drives in, "CarPi" fades in, still loop). Four looping versions built from its frames (keep its part0, new 90-frame part1): **shine, pulse, drive, scan**; generator `make_variations.py` + zips in `C:\Claude\Claude outputs\boot-animations`. User keeps all four; published as **optional downloads** on the GitHub release `boot-animations` (not latest), linked from the README, not built into the APK. Night logo `CarPi-logo-night-1024x600.png` copied to the Pi's `/sdcard/Pictures` for use as wallpaper. **Night logo in the apps (19 Dec, tested):** user chose About style **B** (logo beside the name) with a **see-through** logo (`res/drawable-nodpi/carpi_logo.png`, 720×240, trimmed to the car) on the logo's navy `#0B1020` in all three apps (CarPi About panel, CarPi Radio's About pop-up with amber headings kept, BT Music's About page incl. system bars). CarPi's side menu: corner style **C** (whole menu navy, logo 240×80 dp at the top in place of icon + "CarPi"). **Launcher icons (19 Dec, tested):** all three apps: adaptive icon, background navy `#0B1020` (`@color/icon_background`), foreground `drawable-nodpi/ic_launcher_fg.png` (432 px): a **large pink mark** with the logo's "CarPi" text below (white Car, pink Pi), **no car outline, no border** (a border can't follow the launcher's mask shape). Marks: CarPi = steering wheel, CarPi Radio = retro radio (Radio's icon was a plain drawable, now adaptive), BT Music = double note. The old icon (design C) is replaced; generator scripts and sheets in `C:\Claude\Claude outputs\icon-ideas`. Wallpapers `CarPi-Wallpaper 01.png` / `02.png` are in the Pi's `/sdcard/Pictures` (21 Dec: the old ones and Wallpaper.jpg deleted; later replaced by the user's new `Wallpaper 01/02.png`, same names on the Pi. If the Gallery (LineageOS Glimpse) keeps old thumbnails, force-stop it and delete its `cache` folder with root). **New versions of the four CarPi animations** (21 Dec, from `C:\Claude\boot-animations`, 1024×600 30 fps, part0 75 + part1 90 frames) copied over the Pi's `/sdcard/boot-animations` ones; the user chose one again on the Boot page and it is active (the GitHub `boot-animations` release assets were replaced with these on 21 Dec). **New logo 21 Dec** (`C:\Claude\CarPi-Logo.png`, 2048×1200: car now facing right, new wheels): `carpi_logo.png` remade (720×279, see-through, generator `C:\Claude\Claude outputs\make_logo.py`) in all three apps (CarPi About + side menu, Radio About pop-up, BT Music About), checked by the user. The BT Music top bar and the popup fallback use the app icon (`ic_app.png`, no car), so they were unchanged. README screenshots still predate the logo; the logo file is now `C:\Claude\CarPi-Logo.png`.
   - **Start-up apps (user request 21 Dec, handover `C:\Claude\Claude outputs\CarPi-startup-apps-handover.md`, tested 21 Dec):** on the **Boot** page between Boot animation and Start-up sound (user's choice: layout A, a summary block + **Choose apps…** pop-up tick list; the handover's **Apply recommended** and **Reset all** buttons were dropped by the user; spelling **"Start-up"** everywhere). `startup/BootApps.kt`: apps with BOOT_COMPLETED / LOCKED_BOOT_COMPLETED / QUICKBOOT_POWERON receivers (apps switched off whole by the debloat are left out, as are apps whose receivers never ran). Untick = root `pm disable --user 0 pkg/receiver` for its running receivers; tick = `pm default-state`. CarPi's record: `/data/adb/carpi/boot_apps.conf`. Rows: icon, name, package, "started N s after the home screen", amber warning lines (handover 3.3; system apps hidden behind **Show system apps**), "This also handles …" (other jobs of the same receiver, found by querying common intents), and **"Has a widget on the home screen: it still starts for that"** (root `dumpsys appwidget`): found when Clock, unticked, still started for its widget (`DigitalAppWidgetProvider`). Warned apps ask to confirm. CarPi's row is locked on. Start times: BootReceiver copies `logcat -b events` (am_proc_start, wm_boot_animation_done) 2 min after start-up to `files/boot_starts.txt` (matched to `/proc/sys/kernel/random/boot_id`, as the RTC has no battery). Export/Import: `boot.apps=1` + `boot.off=pkg/receiver` lines; an import switches off exactly those and puts back what CarPi had switched off before (older files without `boot.apps` leave it alone). Notes: **Poweramp has no boot receiver** (it starts when the USB stick is mounted, which it needs), so it isn't listed; LineageOS **Profiles**' StartUpReceiver was already off before CarPi (not CarPi's doing; leave it). Tested: list, warnings, widget note, Clock untick/tick, Play services confirm + Cancel, export, import. **Result (21 Dec):** user unticked adservices, Device diagnostics, Federated compute, Health Connect, On-device personalisation, Calendar storage, Partner setup, Setup wizard, Updater, Maps, MTP, Clock: 9 fewer app starts in the ~33 s after the home screen (41 → 32), burst over ~3 s sooner; Maps still starts (WorkManager, not boot), Clock for its widget. Home screen 62 s vs ~69 s (probably chance: boot receivers run after it). User: "seems OK".
   - **BT music stutter (21 Dec, parked by the user, "not overly important"):** short gaps while Wi-Fi was on 5 GHz (ch 36, power save off), no throttling, CPU fine. AudioFlinger showed underruns on the Bluetooth sink track (uid 1002, 44.1 kHz AAudio): +693 frames just before 15:00:32 and +2894 (~66 ms) at ~15:01:07, buffer dipping to 742/7534, so the audio arrives late over the Bluetooth link. Suspects in order: **USB 3 noise** on the Pi 4's 2.4 GHz radio (both blue ports in use: the faulty music stick and the screen touch), the phone's position, the phone's own 2.4 GHz Wi-Fi. Next step if resumed: unplug the music stick from the blue port and re-log (`dumpsys media.audio_flinger`, the uid-1002 track's Underruns column).
   - **Media player ignores CarPi Radio (user request 21 Dec, tested):** `MediaWatcher.IGNORED` (CarPi Radio's package): no track popup, no Now playing on the Media player page, not offered in the Player list.

---

## 3. Hardware specification

### 3.1 Car
| Item | Detail |
|---|---|
| Car | 2000 Honda Prelude 2.2VTi (UK, 5th generation). Front doors: door speaker + tweeter each. Aerial in the rear window |
| Replaces | Xtrons TB700L Android head unit |
| Steering wheel | 7th-gen Accord wheel, SWC = KEY1 + GND (see 2.2) |
| Harness | Blue Honda 20-pin plug → ISO via Connects2 **CT20HD02** |
| Fitting | Connects2 CT23UN02 double-DIN cage; 1.5 mm aluminium mounting plate (to make) |

### 3.2 Pi stack and peripherals
| Part | Detail |
|---|---|
| SBC | Raspberry Pi 4 (8 GB) |
| Stack | Pi 4 → Waveshare cooler + fan → **Raspberry Pi DAC+** → GPIO extender → **CarPiHAT V1.1** (TJD) |
| CarPiHAT | MAIN LOOM: 1 GND, 2 ILLUM, 3 12V CONST, 4 GND, 5 12V SWITCH, 6 REVERSE. AUX OUT: 1 GND spare, 2 OUT0 → amp remote, 3 GND, 4 OUT1 → fan. Onboard 4A fuse, outputs 1A each. RTC DS1307 (**no battery**). Safe-shutdown latch (`gpio-poweroff` on GPIO25) |
| Extra fan | Akasa 80 mm, 12V, on OUT1 (via the 4-way block) |
| Display | **Waveshare 7HP-CAPQLED** (Pi Hut WAV-18625): 7" QLED IPS **1024×600**, density 160, capacitive USB touch, **HDMI** (FPC kit into HDMI0). Sockets: HDMI, "Touch" micro-USB (via a **USB power blocker**, so the Pi does not power the screen), "Power Only" micro-USB (from the converter), HP 3.5 mm. OSD buttons. Red and green LEDs on the back (meaning unconfirmed) |
| Audio | DAC+ line out → **Pioneer GM-DX104** 4-channel amp (own 15A fuse; gain at minimum; FILTER OFF; remote from OUT0) |
| SDR | Nooelec NESDR SMArt v5 (R820T) for CarPi Radio |
| GPS | USB GPS `/dev/ttyACM0`, 1 Hz |
| USB hub | Official Raspberry Pi USB 3 Hub, self-powered via USB-C from the converter. **19 Dec:** the Nooelec dongle (hub port 1-1.4.1) dropped and reconnected once by itself (GPS and hub stayed connected, no under-voltage). Cables swapped with the music stick's for diagnosis; if it drops again, suspect the port or the dongle's plug. CarPi Radio 1.074 no longer opens on a reconnect |
| DC-DC | **CPT 15W**: 12V → 5V 3A across **two USB-A outputs** (1 → hub, 2 → screen Power Only). Fed from **ACC**, so screen + hub go off the moment the ignition is off |
| Storage | SD card (Android) + 128 GB USB stick (music, m4a). **19 Dec: the SanDisk stick is faulty** (gone into write-protect mode, mounts read-only; music still plays). User is replacing it soon |
| Planned | **SparkFun Pro Micro RP2040** (SWC; maybe battery voltage). Possibly an input-only USB mic (see 3.4) |
| Spare | Olimex USB-CAP (2 × 1000 µF inline USB) |

### 3.3 USB layout (blue = USB 3, black = USB 2)
| Port | Device |
|---|---|
| Blue 1 | 128 GB music stick |
| Blue 2 | Screen Touch (through the power blocker) |
| Black 1 | Powered hub → Nooelec, GPS, RP2040 or mic |
| Black 2 | RP2040 or mic (space dependent) |

### 3.4 Microphone / USB audio
Existing car mic: 3.5 mm mono electret. **Any USB audio device with a playback side (e.g. the UGREEN adapter, "C-Media USB Audio Device") takes over ALL audio output** when plugged in. Pending test: Developer options **"Disable USB audio routing"**. Otherwise an input-only USB mic (check `/proc/asound/cardN/stream0` shows Capture only). Relevant only if calls ever go through the Pi; the plan in 2.3 uses the phone's speakerphone instead.

### 3.5 Power and wiring
| Item | Detail |
|---|---|
| Leads | Three leads joined by 8-pin ISO blocks: **car adapter lead** (car only; Perm 5A fuse, ACC 3A fuse + Y-split), **CarPi lead** (to CarPiHAT + converter; labelled "CarPi only"), **bench test lead** (indoors; toggle switch = ACC) |
| Kill switch | Hidden switch on Perm (in the car): off only ≥ 20 s after ignition off |
| Standby draw | 3.78 mA |
| Shutdown | Ignition off → media paused + amp off at once → Android shuts down after `DELAY` s → latch releases power |
| Details | Wiring document `Amp_CarPiHAT_ISO_wiring.docx/.pdf` in `C:\Claude\Claude outputs` |

---

## 4. Software specification
| Item | Detail |
|---|---|
| OS | **KonstaKANG LineageOS 24.0 (Android 17)** for Pi 4, build 20261118. MindTheGapps 17.0.0 arm64. **Magisk v31.1** |
| adb | `adb connect <Pi's IP>:5555` (address in CLAUDE.local.md). Root: `adb shell su -c "single command"` (one command per call; redirects inside `su -c` run unprivileged, use `dd`/`tee`). Logs: `adb logcat -d -s <TAG> AndroidRuntime \| Out-File -Encoding utf8 "C:\Claude\<name>.txt"` |
| SSH | Root key and session name in CLAUDE.local.md |
| Boot config | `/boot/config_user.txt`: `dtoverlay=rpi-dacplus`, `dtoverlay=gpio-poweroff,gpiopin=25,active_low`, `dtoverlay=i2c-rtc,ds1307`, `camera_auto_detect=0`. `resolution.txt` empty. Always edit `config_user.txt`; **never pull GPIO21 low** |
| Audio | Raspberry Pi settings: Audio device = DAC |
| Launcher | Trebuchet, 3-button navigation, taskbar (a car launcher may come later) |
| Apps | Google Maps, **Poweramp** (pauses on ACTION_SHUTDOWN), Magisk, BlackVue, welle.io 2.4, SDR Touch, SDR driver (`marto.rtl_tcp_andro`), **CarPi Radio** (finished). 33 packages debloated with `pm disable-user` |
| Script | `/data/adb/service.d/carpihat_ign.sh` (see 2.6), installed by the CarPi app |
| User's laptop | Windows 10: Git for Windows 2.56.1, Temurin JDK 17, Android SDK 34, Python 3.14, Notepad++ |
| OTA updates | KonstaKANG OTA zip in recovery, then reflash Magisk (the script and the app's root features need it) |
| Known issue | **Wi-Fi sometimes failed to reconnect after boot** (15–18 Dec): the home router refused the Pi (assoc reject status 16) on a DFS 5 GHz channel, and Wi-Fi power save was on. Fixes: the script keeps Wi-Fi power save off (checked every 30 s), and the router's 5 GHz was moved to **channel 36** (non-DFS) on 18 Dec. **No drops since** (user, 18 Dec): treated as fixed. Full history and network names in CLAUDE.local.md |
| adb quoting | From PowerShell use `adb shell --% "su -c '...'"` (whole command in one quoted string), otherwise only the first command runs as root |

---

## 5. Things to ask the user early
1. Is the RP2040 wired yet (2.2k pull-up, 4-way block)?
2. Battery-voltage sensing: OK to add the divider to the RP2040?
3. Build order (2.12).
