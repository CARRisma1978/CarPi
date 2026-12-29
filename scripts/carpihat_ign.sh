#!/system/bin/sh
# CarPiHAT helper for KonstaKANG LineageOS (Magisk service.d script)
#
# Installed, updated and started by the CarPi app (Fan & power), as
# /data/adb/service.d/carpihat_ign.sh (chmod 755). Magisk runs it at boot.
#
# What it does:
#  - Ignition watch: when the switched 12V (IGN) goes off, pauses any playing
#    media straight away, switches OUT0 off (amp remote), then shuts
#    Android down after DELAY seconds unless the ignition comes back on.
#    If the ignition comes back on in time, OUT0 goes back on and the media
#    resumes (only if this script was the one that paused it).
#  - OUT0: on once Android has booted and the ignition is on (amp remote).
#  - OUT1: Akasa cooling fan. FAN_MODE 2 (Auto): switched by CPU temperature,
#    on at FAN_ON C, off below FAN_OFF C, runs at least FAN_MIN_RUN seconds once
#    started. FAN_MODE 1: always on. FAN_MODE 0: always off. The CarPi app's
#    Test fan button creates FAN_TEST: the fan then runs for 10 s whatever the mode.
#  - ILLUM: when the car lights have been on/off for ILLUM_STEADY s, tells the
#    CarPi app, which applies the night actions chosen there (screen dim, dark
#    theme). Without the app it switches Android's dark theme itself.
#  - Boot animation: once Android has started, unmounts the animation chosen in the
#    CarPi app. Left mounted, it stops Android closing its storage cleanly at
#    shutdown, and the next start-up is held up by a repair.
#  - Wallpaper picker (PICKER_FIX 1): Android's Wallpaper and style page measures its
#    pictures as 0 wide on this screen. A copy of the picker in memory gets that one
#    step switched off and stands in for the original, which is never changed.
#  - RTC: saves the system time to the CarPiHAT clock chip before shutdown.
#
# Settings come from CONF (/data/adb/carpi/carpi.conf), edited by the CarPi
# app. The file is checked every loop and re-read when it changes, so new
# values apply without a restart. Missing or bad values keep the defaults
# below. If the file is missing, it is created with the defaults.
#
# Changes:
#  29 Dec 2026: PICKER_FIX, the Wallpaper and style page's missing pictures.
#  23 Dec 2026: boot animation file released after start-up.
#  18 Dec 2026: FAN_MODE (Off / On / Auto) and the Test fan run (FAN_TEST).
#  15 Dec 2026: settings read from CONF; installed by the CarPi app.
#               Wi-Fi power saving kept off (the hub dropped the Pi with
#               reason 16, group-key timeout, and then refused it).
#               Lights reported to the CarPi app after 3 s steady.
#   2 Dec 2026: temperature-controlled fan on OUT1.
#  30 Nov 2026: playing-check also matches Android 17 wording "state=PLAYING(3)";
#               pause media (key 127) the moment the ignition goes off.
#
# Log: /data/local/tmp/carpihat_ign.log

GPIO_DIR=/sys/class/gpio

# sysfs GPIO numbers (gpiochip base 512 + BCM number)
IGN=524      # BCM12 - switched 12V / ignition sense
ILLUM=525    # BCM13 - illumination (lights) input
OUT0=539     # BCM27 - 12V output 0 (amp remote)
OUT1=534     # BCM22 - 12V output 1 (Akasa cooling fan)

IGN_ON=1        # value read when the ignition is on (12V present)
ILLUM_ON=1      # value read when the lights are on (12V present)
USE_OUT0=1      # 1 = drive OUT0, 0 = leave it alone
USE_ILLUM=1     # 1 = report the lights (ILLUM) to CarPi, 0 = ignore lights
ILLUM_STEADY=3  # lights must be steady this many seconds before acting
CARPI_PKG=io.github.carrisma1978.carpi
USE_MEDIA=1     # 1 = pause media on ignition off (and resume if it comes back)
USE_FAN=1       # 1 = control the fan on OUT1, 0 = leave OUT1 alone
MIN_YEAR=2026   # don't save the clock to the RTC if the year looks wrong
TEMP_FILE=/sys/class/thermal/thermal_zone0/temp

# --- Defaults for the settings in CONF (used if the file or a value is missing/bad) ---
DEF_DELAY=10        # seconds of ignition-off before shutting down   (5-120)
DEF_POLL=2          # seconds between ignition checks                (1-10)
DEF_FAN_ON=50       # fan ON at or above this CPU temperature, C     (30-85)
DEF_FAN_OFF=40      # fan OFF below this CPU temperature, C          (25-80, below FAN_ON)
DEF_FAN_MIN_RUN=120 # once on, the fan runs at least this many s     (0-600)
DEF_FAN_CHECK=15    # seconds between temperature checks             (5-120)
DEF_FAN_MODE=2      # 0 = fan off, 1 = fan always on, 2 = auto       (0-2)
DEF_PICKER_FIX=0    # 1 = fix Android's wallpaper picker              (0-1)

CONF_DIR=/data/adb/carpi
CONF=$CONF_DIR/carpi.conf
FAN_TEST=$CONF_DIR/fan_test   # created by the CarPi app: run the fan for 10 s

LOG=/data/local/tmp/carpihat_ign.log
export PATH=/system/bin:/system/xbin:/vendor/bin:/sbin:$PATH

log() {
    echo "$(date '+%Y-%m-%d %H:%M:%S') $*" >> "$LOG"
}

# ---------- settings file ----------

write_default_conf() {
    mkdir -p "$CONF_DIR"
    chmod 700 "$CONF_DIR"
    {
        echo "# CarPi settings, read by carpihat_ign.sh. Edit in the CarPi app."
        echo "DELAY=$DEF_DELAY"
        echo "POLL=$DEF_POLL"
        echo "FAN_ON=$DEF_FAN_ON"
        echo "FAN_OFF=$DEF_FAN_OFF"
        echo "FAN_MIN_RUN=$DEF_FAN_MIN_RUN"
        echo "FAN_CHECK=$DEF_FAN_CHECK"
        echo "FAN_MODE=$DEF_FAN_MODE"
        echo "PICKER_FIX=$DEF_PICKER_FIX"
    } > "$CONF.tmp" && mv "$CONF.tmp" "$CONF"
    chmod 600 "$CONF"
    log "created $CONF with defaults"
}

# in_range VALUE MIN MAX -> true if VALUE is a whole number between MIN and MAX
in_range() {
    case "$1" in ''|*[!0-9]*) return 1 ;; esac
    [ "${#1}" -le 5 ] && [ "$1" -ge "$2" ] && [ "$1" -le "$3" ]
}

load_conf() {
    # Start from the defaults, then take each valid value from the file.
    # The file is parsed line by line (never run as a script).
    n_delay=$DEF_DELAY; n_poll=$DEF_POLL; n_on=$DEF_FAN_ON; n_off=$DEF_FAN_OFF
    n_run=$DEF_FAN_MIN_RUN; n_check=$DEF_FAN_CHECK; n_mode=$DEF_FAN_MODE
    n_picker=$DEF_PICKER_FIX
    bad=""
    if [ -f "$CONF" ]; then
        while IFS='=' read -r key val || [ -n "$key" ]; do
            key=$(echo "$key" | tr -d ' \r')
            val=$(echo "$val" | tr -d ' \r')
            case "$key" in
                ''|\#*) ;;
                DELAY)       if in_range "$val" 5 120;  then n_delay=$val; else bad="$bad $key"; fi ;;
                POLL)        if in_range "$val" 1 10;   then n_poll=$val;  else bad="$bad $key"; fi ;;
                FAN_ON)      if in_range "$val" 30 85;  then n_on=$val;    else bad="$bad $key"; fi ;;
                FAN_OFF)     if in_range "$val" 25 80;  then n_off=$val;   else bad="$bad $key"; fi ;;
                FAN_MIN_RUN) if in_range "$val" 0 600;  then n_run=$val;   else bad="$bad $key"; fi ;;
                FAN_CHECK)   if in_range "$val" 5 120;  then n_check=$val; else bad="$bad $key"; fi ;;
                FAN_MODE)    if in_range "$val" 0 2;    then n_mode=$val;  else bad="$bad $key"; fi ;;
                PICKER_FIX)  if in_range "$val" 0 1;    then n_picker=$val; else bad="$bad $key"; fi ;;
                *) bad="$bad $key" ;;
            esac
        done < "$CONF"
    fi
    if [ "$n_off" -ge "$n_on" ]; then
        bad="$bad FAN_OFF>=FAN_ON"
        n_on=$DEF_FAN_ON; n_off=$DEF_FAN_OFF
    fi
    DELAY=$n_delay; POLL=$n_poll; FAN_ON=$n_on; FAN_OFF=$n_off
    FAN_MIN_RUN=$n_run; FAN_CHECK=$n_check; FAN_MODE=$n_mode
    PICKER_FIX=$n_picker
    [ -n "$bad" ] && log "WARNING: bad settings in $CONF (defaults used):$bad"
    log "settings: DELAY=$DELAY POLL=$POLL FAN_ON=$FAN_ON FAN_OFF=$FAN_OFF FAN_MIN_RUN=$FAN_MIN_RUN FAN_CHECK=$FAN_CHECK FAN_MODE=$FAN_MODE PICKER_FIX=$PICKER_FIX"
}

conf_stamp() {
    # changes whenever the file is replaced or edited
    stat -c '%Y %s %i' "$CONF" 2>/dev/null
}

check_conf() {
    stamp=$(conf_stamp)
    if [ "$stamp" != "$conf_stamp_last" ]; then
        conf_stamp_last=$stamp
        log "settings file changed - reloading"
        load_conf
    fi
}

# ---------- pins ----------

setup_pin() {
    # $1 = gpio number, $2 = in/out
    if [ ! -d "$GPIO_DIR/gpio$1" ]; then
        echo "$1" > "$GPIO_DIR/export" 2>/dev/null
        sleep 1
    fi
    echo "$2" > "$GPIO_DIR/gpio$1/direction" 2>/dev/null
}

read_pin() {
    cat "$GPIO_DIR/gpio$1/value" 2>/dev/null
}

out0() {
    [ "$USE_OUT0" = "1" ] || return 0
    echo "$1" > "$GPIO_DIR/gpio$OUT0/value" 2>/dev/null
}

set_night() {
    /system/bin/cmd uimode night "$1" >/dev/null 2>&1
}

report_lights() {
    # $1 = ILLUM pin value. The CarPi app decides what happens (dim, dark theme);
    # without the app, fall back to switching the dark theme here.
    if [ "$1" = "$ILLUM_ON" ]; then on=true; word=ON; else on=false; word=OFF; fi
    if /system/bin/pm path "$CARPI_PKG" >/dev/null 2>&1; then
        /system/bin/am broadcast -a "$CARPI_PKG.action.LIGHTS" --ez on "$on" \
            -n "$CARPI_PKG/.night.LightsReceiver" >/dev/null 2>&1
        log "lights $word - told CarPi"
    else
        if [ "$on" = "true" ]; then set_night yes; else set_night no; fi
        log "lights $word - CarPi not installed, dark theme $word"
    fi
}

# ---------- media ----------

media_playing() {
    # true if any media session is currently playing (PlaybackState 3)
    /system/bin/dumpsys media_session 2>/dev/null | grep -qF -e "state=PlaybackState {state=3" -e "state=PLAYING(3)"
}

media_pause() {
    # Pause whatever is playing. Remembers whether we paused something.
    PAUSED_BY_US=0
    [ "$USE_MEDIA" = "1" ] || return 0
    if media_playing; then
        /system/bin/input keyevent 127 >/dev/null 2>&1   # KEYCODE_MEDIA_PAUSE
        PAUSED_BY_US=1
        log "media paused"
    fi
}

media_resume() {
    [ "$USE_MEDIA" = "1" ] || return 0
    if [ "$PAUSED_BY_US" = "1" ]; then
        /system/bin/input keyevent 126 >/dev/null 2>&1   # KEYCODE_MEDIA_PLAY
        log "media resumed"
    fi
    PAUSED_BY_US=0
}

# ---------- fan ----------

uptime_s() {
    cut -d. -f1 /proc/uptime
}

cpu_temp() {
    # CPU temperature in whole degrees C (file is in millidegrees)
    t=$(cat "$TEMP_FILE" 2>/dev/null)
    [ -n "$t" ] && echo $((t / 1000))
}

fan_set() {
    # $1 = 1 (on) or 0 (off)
    echo "$1" > "$GPIO_DIR/gpio$OUT1/value" 2>/dev/null
}

fan_check() {
    [ "$USE_FAN" = "1" ] || return 0
    now=$(uptime_s)

    # Test fan (CarPi app): on for 10 s whatever the mode, then back as it was.
    if [ -f "$FAN_TEST" ]; then
        rm -f "$FAN_TEST"
        fan_test_until=$((now + 10))
        fan_set 1
        log "fan test: on for 10s"
    fi
    if [ "$fan_test_until" -gt 0 ]; then
        [ "$now" -lt "$fan_test_until" ] && return 0
        fan_test_until=0
        fan_set "$fan_state"
        log "fan test done"
    fi

    # Off / On modes: applied straight away, no temperature check.
    case "$FAN_MODE" in
        0)  fan_mode_last=0
            if [ "$fan_state" != "0" ]; then fan_set 0; fan_state=0; log "fan OFF (mode Off)"; fi
            return 0 ;;
        1)  fan_mode_last=1
            if [ "$fan_state" != "1" ]; then fan_set 1; fan_state=1; fan_started=$now; log "fan ON (mode On)"; fi
            return 0 ;;
    esac

    # Auto: by CPU temperature. Coming from Off or On, start fresh: fan off,
    # then the temperature check below switches it on at once if it is hot.
    if [ "$fan_mode_last" != "2" ]; then
        fan_mode_last=2
        fan_set 0
        fan_state=0
        fan_last_check=0
        log "fan mode Auto"
    fi
    [ $((now - fan_last_check)) -ge "$FAN_CHECK" ] || return 0
    fan_last_check=$now
    temp=$(cpu_temp)
    [ -n "$temp" ] || return 0
    if [ "$fan_state" = "0" ]; then
        if [ "$temp" -ge "$FAN_ON" ]; then
            fan_set 1
            fan_state=1
            fan_started=$now
            log "fan ON at ${temp}C"
        fi
    else
        if [ "$temp" -lt "$FAN_OFF" ] && [ $((now - fan_started)) -ge "$FAN_MIN_RUN" ]; then
            fan_set 0
            fan_state=0
            log "fan OFF at ${temp}C (ran $((now - fan_started))s)"
        fi
    fi
}

# ---------- Wi-Fi ----------

wifi_check() {
    # The Pi's Wi-Fi turns power saving back on whenever it reconnects, so check
    # every 30 s and switch it off again (it made the hub drop and refuse the Pi).
    now=$(uptime_s)
    [ $((now - wifi_last_check)) -ge 30 ] || return 0
    wifi_last_check=$now
    command -v iw >/dev/null 2>&1 || return 0
    if iw dev wlan0 get power_save 2>/dev/null | grep -q ': on'; then
        iw dev wlan0 set power_save off 2>/dev/null && log "Wi-Fi power saving switched off"
    fi
}

# ---------- clock ----------

save_rtc() {
    year=$(date +%Y)
    if [ "$year" -ge "$MIN_YEAR" ]; then
        if hwclock -w 2>/dev/null; then
            log "saved time to RTC ($(date '+%Y-%m-%d %H:%M:%S'))"
        else
            log "WARNING: could not write RTC"
        fi
    else
        log "date looks wrong ($year) - not saving to RTC"
    fi
}

# ---------- boot animation ----------

ANIM=/system/product/media/bootanimation.zip
ANIM_SHOWN=/dev/carpi_bootanim_md5   # for the app's Boot page; gone at power-off

anim_mounted() {
    nsenter -t 1 -m -- grep -qE ' /(system/)?product/media/bootanimation.zip ' /proc/mounts
}

# Magisk mounts it again at the next start-up. Tried for up to a minute, as the
# animation may still be playing.
release_anim() {
    n=0
    while anim_mounted; do
        if [ "$(getprop init.svc.bootanim)" != "running" ]; then
            md5=$(nsenter -t 1 -m -- md5sum $ANIM | cut -d' ' -f1)
            if nsenter -t 1 -m -- umount $ANIM 2>/dev/null; then
                echo "$md5" > $ANIM_SHOWN
                log "boot animation file released"
                return
            fi
        fi
        n=$((n + 1))
        if [ "$n" -ge 30 ]; then
            log "WARNING: could not release the boot animation file"
            return
        fi
        sleep 2
    done
}

# ---------- wallpaper picker ----------

# Only for this exact picker: any other (after a KonstaKANG update) is left alone.
PICKER=/system/system_ext/priv-app/ThemePicker/ThemePicker.apk
PICKER_PKG=com.android.wallpaper
PICKER_SIZE=49200578
PICKER_MD5=3cd234f2705fada55aa62032c6152179
PICKER_FIXED_MD5=ed9d9db3decc3b1c4692739324984d38
PICKER_COPY=/dev/carpi_picker.apk   # in memory: nothing on the SD card is held open
PICKER_STATE=/dev/carpi_picker      # on / applying / off / nofit / failed, for the app
PICKER_LOCK=/dev/carpi_picker.lock

picker_mounted() {
    nsenter -t 1 -m -- grep -q " $PICKER " /proc/mounts
}

picker_put() {
    # $1 = position in the file, $2 = the new bytes
    printf "$2" | dd of=$PICKER_COPY bs=1 seek="$1" conv=notrunc 2>/dev/null
}

picker_md5() {
    md5sum "$1" 2>/dev/null | cut -d' ' -f1
}

picker_on() {
    if picker_mounted; then echo on > $PICKER_STATE; return; fi
    echo applying > $PICKER_STATE
    # just started up: let the home screen and the other apps go first
    [ "$(uptime_s)" -lt 120 ] && sleep 20
    if [ "$(picker_md5 $PICKER)" != "$PICKER_MD5" ]; then
        echo nofit > $PICKER_STATE
        log "wallpaper picker: not the version this fix is for - left alone"
        return
    fi
    cp $PICKER $PICKER_COPY
    # WallpaperPickerEntry$1.run() returns at once; the rest are checksums.
    picker_put 24347218 '\017\136\324\135'
    picker_put 24347260 '\122\221\122\051\021\275\123\001\164\046\131\357\304\140\212\316\167\344\241\270\075\070\253\012'
    picker_put 28461148 '\016\000\000\000'
    picker_put 49044843 '\017\136\324\135'
    chown 0:0 $PICKER_COPY
    chmod 644 $PICKER_COPY
    chcon u:object_r:system_file:s0 $PICKER_COPY
    if [ "$(picker_md5 $PICKER_COPY)" = "$PICKER_FIXED_MD5" ] &&
            nsenter -t 1 -m -- mount -o bind $PICKER_COPY $PICKER; then
        /system/bin/am force-stop $PICKER_PKG >/dev/null 2>&1
        echo on > $PICKER_STATE
        log "wallpaper picker fix on"
    else
        rm -f $PICKER_COPY
        echo failed > $PICKER_STATE
        log "WARNING: could not apply the wallpaper picker fix"
    fi
}

picker_off() {
    if picker_mounted; then
        /system/bin/am force-stop $PICKER_PKG >/dev/null 2>&1
        nsenter -t 1 -m -- umount $PICKER 2>/dev/null || nsenter -t 1 -m -- umount -l $PICKER
        log "wallpaper picker fix off"
    fi
    rm -f $PICKER_COPY
    if [ "$(stat -c %s $PICKER)" = "$PICKER_SIZE" ]; then echo off; else echo nofit; fi > $PICKER_STATE
}

picker_check() {
    # In the background, one at a time, so the ignition check is never held up.
    [ "$PICKER_FIX" != "$picker_last" ] || return 0
    mkdir $PICKER_LOCK 2>/dev/null || return 0
    picker_last=$PICKER_FIX
    {
        if [ "$PICKER_FIX" = "1" ]; then picker_on; else picker_off; fi
        rmdir $PICKER_LOCK
    } &
}

# ---------- main loop ----------

watch_car() {
    # wait for Android to finish booting
    until [ "$(getprop sys.boot_completed)" = "1" ]; do
        sleep 2
    done

    # keep the log from growing forever
    if [ -f "$LOG" ] && [ "$(wc -c < "$LOG")" -gt 100000 ]; then
        mv "$LOG" "$LOG.old"
    fi

    [ -f "$CONF" ] || write_default_conf
    conf_stamp_last=$(conf_stamp)
    load_conf

    setup_pin $IGN in
    if [ -z "$(read_pin $IGN)" ]; then
        log "ERROR: can't read ignition pin gpio$IGN - script stopped"
        exit 1
    fi
    [ "$USE_ILLUM" = "1" ] && setup_pin $ILLUM in
    [ "$USE_OUT0" = "1" ] && setup_pin $OUT0 out
    fan_state=0
    fan_started=0
    fan_last_check=0
    fan_test_until=0
    fan_mode_last=2
    rm -f "$FAN_TEST"
    wifi_last_check=0
    if [ "$USE_FAN" = "1" ]; then
        setup_pin $OUT1 out
        fan_set 0
    fi

    ign=$(read_pin $IGN)
    lights=""
    [ "$USE_ILLUM" = "1" ] && lights=$(read_pin $ILLUM)
    log "started (ignition: $ign, lights: ${lights:-n/a}, CPU: $(cpu_temp)C, clock: $(date '+%Y-%m-%d %H:%M:%S'))"

    if [ "$ign" = "$IGN_ON" ]; then
        out0 1
        log "OUT0 on (amp)"
    fi

    release_anim &
    rmdir $PICKER_LOCK 2>/dev/null   # left by a copy of this script that was stopped
    picker_last=""

    last_lights=""
    lights_seen=""
    lights_since=0
    off=0
    PAUSED_BY_US=0

    while true; do
        check_conf

        ign=$(read_pin $IGN)

        if [ "$ign" != "$IGN_ON" ]; then
            if [ "$off" -eq 0 ]; then
                media_pause
                out0 0
                log "ignition OFF - OUT0 off, shutting down in ${DELAY}s unless it comes back on"
            fi
            off=$((off + POLL))
            if [ "$off" -ge "$DELAY" ]; then
                log "ignition off for ${off}s - shutting down"
                save_rtc
                [ "$USE_FAN" = "1" ] && fan_set 0
                sync
                /system/bin/svc power shutdown || /system/bin/reboot -p
                exit 0
            fi
        else
            if [ "$off" -gt 0 ]; then
                out0 1
                log "ignition back ON after ${off}s - shutdown cancelled, OUT0 on"
                media_resume
                off=0
            fi
        fi

        if [ "$USE_ILLUM" = "1" ]; then
            lights=$(read_pin $ILLUM)
            if [ -n "$lights" ] && [ "$lights" != "$last_lights" ]; then
                # Only act once the lights have been steady for ILLUM_STEADY s
                # (flashing the headlights shouldn't flip anything). The first
                # reading after start is reported straight away.
                now=$(uptime_s)
                if [ "$lights" != "$lights_seen" ]; then
                    lights_seen=$lights
                    lights_since=$now
                fi
                if [ -z "$last_lights" ] || [ $((now - lights_since)) -ge "$ILLUM_STEADY" ]; then
                    report_lights "$lights"
                    last_lights=$lights
                fi
            else
                lights_seen=$lights
            fi
        fi

        fan_check
        wifi_check
        picker_check

        sleep $POLL
    done
}

watch_car &
