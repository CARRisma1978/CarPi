package io.github.carrisma1978.carpi

import android.app.Activity
import io.github.carrisma1978.carpi.panels.AboutPanel
import io.github.carrisma1978.carpi.panels.CallsPanel
import io.github.carrisma1978.carpi.panels.DisplayPanel
import io.github.carrisma1978.carpi.panels.FanPowerPanel
import io.github.carrisma1978.carpi.panels.HwMonitorPanel
import io.github.carrisma1978.carpi.panels.MediaPlayerPanel
import io.github.carrisma1978.carpi.panels.Panel
import io.github.carrisma1978.carpi.panels.PlaceholderPanel
import io.github.carrisma1978.carpi.panels.StartupSoundPanel
import io.github.carrisma1978.carpi.panels.SwcPanel

/** The side-menu sections, in menu order. buildStep = when the feature is planned (CLAUDE.md 2.12). */
enum class Section(val id: String, val title: String, val buildStep: Int, val summary: String) {
    SWC("swc", "Steering wheel", 8,
        "Test the steering-wheel buttons live, learn each one and choose what short and long presses do."),
    CALLS("calls", "Calls", 9,
        "Hands-free calling with CarPi Link on the phone: caller name, Accept, Decline and End call."),
    DISPLAY("display", "Display", 3,
        "Dim the screen from a Quick Settings tile, and choose what happens when the headlights are on."),
    FAN_POWER("fan_power", "Fan & power", 2,
        "Fan on/off temperatures, minimum run time and the shutdown delay, without editing the script."),
    HW_MONITOR("hw_monitor", "HW monitor", 5,
        "A home-screen widget and an on-top box with CPU temperature and use, throttling, RAM, SD card and fan."),
    POWERAMP("poweramp", "Media player", 6,
        "Show the title, artist and album art briefly when the track changes and the player is in the background."),
    STARTUP_SOUND("startup_sound", "Start-up sound", 7,
        "Play a chosen sound when CarPi starts, once the amp is on."),
    ABOUT("about", "About", 1, "");

    fun createPanel(activity: Activity): Panel = when (this) {
        ABOUT -> AboutPanel(activity)
        FAN_POWER -> FanPowerPanel(activity)
        DISPLAY -> DisplayPanel(activity)
        HW_MONITOR -> HwMonitorPanel(activity)
        POWERAMP -> MediaPlayerPanel(activity)
        SWC -> SwcPanel(activity)
        CALLS -> CallsPanel(activity)
        STARTUP_SOUND -> StartupSoundPanel(activity)
        else -> PlaceholderPanel(activity, this)
    }

    companion object {
        fun fromId(id: String?) = values().firstOrNull { it.id == id } ?: ABOUT
    }
}
