package io.github.carrisma1978.carpi.display

import io.github.carrisma1978.carpi.Root
import io.github.carrisma1978.carpi.power.CarConf

/**
 * Wallpaper Picker Fix: Android's Wallpaper and style page shows no pictures on this screen
 * (it measures them as 0 wide). The script applies and removes the fix, following PICKER_FIX
 * in carpi.conf; this only reads and sets that. Blocking: call off the main thread.
 */
object PickerFix {
    private const val STATE = "/dev/carpi_picker"   // written by the script

    enum class State { ON, APPLYING, OFF, NO_FIT, FAILED, NEEDS_SCRIPT }

    class Status(val wanted: Boolean, val state: State) {
        /** The script has done what the switch asks. */
        val settled get() = when (state) {
            State.APPLYING -> false
            State.ON -> wanted
            State.OFF -> !wanted
            else -> true
        }
    }

    fun status(): Status {
        val r = Root.run("echo W=\$(grep '^PICKER_FIX=' ${CarConf.PATH})", "echo S=\$(cat $STATE 2>/dev/null)")
        val state = when (r.out.lineSequence().firstOrNull { it.startsWith("S=") }?.substring(2)?.trim()) {
            "on" -> State.ON
            "applying" -> State.APPLYING
            "off" -> State.OFF
            "nofit" -> State.NO_FIT
            "failed" -> State.FAILED
            else -> State.NEEDS_SCRIPT
        }
        return Status(r.out.contains("PICKER_FIX=1"), state)
    }

    /** Saves the setting; the script acts on it within a few seconds. Returns an error or null. */
    fun set(on: Boolean): String? {
        val conf = CarConf.load()
        if (!conf.exists) return "Could not read the settings file"
        return CarConf.save(conf.values + ("PICKER_FIX" to if (on) 1 else 0))
    }
}
