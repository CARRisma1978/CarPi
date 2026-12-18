package io.github.carrisma1978.carpi

import android.app.Activity
import io.github.carrisma1978.carpi.panels.AboutPanel
import io.github.carrisma1978.carpi.panels.CallsPanel
import io.github.carrisma1978.carpi.panels.DisplayPanel
import io.github.carrisma1978.carpi.panels.FanPowerPanel
import io.github.carrisma1978.carpi.panels.HwMonitorPanel
import io.github.carrisma1978.carpi.panels.MediaPlayerPanel
import io.github.carrisma1978.carpi.panels.Panel
import io.github.carrisma1978.carpi.panels.StartupSoundPanel
import io.github.carrisma1978.carpi.panels.SwcPanel

/** The side-menu sections, in their default menu order (the user can re-order them by drag and drop). */
enum class Section(val id: String, val title: String) {
    SWC("swc", "Steering wheel"),
    CALLS("calls", "Calls"),
    DISPLAY("display", "Display"),
    FAN_POWER("fan_power", "Fan & power"),
    HW_MONITOR("hw_monitor", "HW monitor"),
    POWERAMP("poweramp", "Media player"),
    STARTUP_SOUND("startup_sound", "Start-up sound"),
    ABOUT("about", "About");

    fun createPanel(activity: Activity): Panel = when (this) {
        ABOUT -> AboutPanel(activity)
        FAN_POWER -> FanPowerPanel(activity)
        DISPLAY -> DisplayPanel(activity)
        HW_MONITOR -> HwMonitorPanel(activity)
        POWERAMP -> MediaPlayerPanel(activity)
        SWC -> SwcPanel(activity)
        CALLS -> CallsPanel(activity)
        STARTUP_SOUND -> StartupSoundPanel(activity)
    }

    companion object {
        fun fromId(id: String?) = values().firstOrNull { it.id == id } ?: ABOUT
    }
}
