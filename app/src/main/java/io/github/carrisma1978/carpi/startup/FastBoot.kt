package io.github.carrisma1978.carpi.startup

import android.util.Log
import io.github.carrisma1978.carpi.Root

/**
 * Faster Start-up: `loglevel=1` in /boot/cmdline.txt. The Pi sends its kernel log to the serial
 * port, which is so slow that it holds up the start-up by many seconds. With this only the most
 * serious messages go there; dmesg and logcat still have everything. (Removing `console=` isn't
 * enough: the device tree switches the serial console on anyway.)
 *
 * A bad cmdline.txt can stop the Pi from starting, so only that one word is added or removed,
 * the file must look as expected, and the new one is checked before it takes the old one's place.
 */
object FastBoot {
    private const val TAG = "CarPiFastBoot"
    private const val FILE = "/boot/cmdline.txt"
    private const val BACKUP = "/boot/cmdline-before-carpi.txt"
    private const val WORD = "loglevel=1"

    /** [on]: null when the file can't be used, with the reason in [problem]. */
    data class State(val on: Boolean?, val problem: String? = null)

    /** Blocking (root). */
    fun state(): State {
        val (line, problem) = read()
        if (line == null) return State(null, problem)
        return State(line.split(' ').lastOrNull { it.startsWith("loglevel=") } == WORD)
    }

    /** From the next start-up. Returns null when done, or an error message. Blocking (root). */
    fun set(on: Boolean): String? {
        val (old, problem) = read()
        if (old == null) return problem
        val new = change(old, on)
        if (new == old) return null
        // In init's mount namespace, where /boot is really mounted (read-only, so unlocked briefly).
        // The lines hold no quotes or other shell characters (checked in read()).
        val r = Root.run(
            "nsenter -t 1 -m -- sh -c '" +
                "[ \"\$(cat $FILE)\" = \"$old\" ] || exit 1; " +
                "ro=; grep -qE \" /boot [a-z0-9]+ ro[, ]\" /proc/mounts && ro=1; " +
                "if [ -n \"\$ro\" ]; then mount -o remount,rw /boot || exit 2; fi; " +
                "cp $FILE $BACKUP && echo \"$new\" > $FILE.new && sync && " +
                "[ \"\$(cat $FILE.new)\" = \"$new\" ] && mv $FILE.new $FILE; " +
                "rm -f $FILE.new; sync; " +
                "if [ -n \"\$ro\" ]; then mount -o remount,ro /boot; fi; " +
                "[ \"\$(cat $FILE)\" = \"$new\" ]'",
            timeoutMs = 30_000,
        )
        Log.i(TAG, "${if (on) "on" else "off"}: ${if (r.ok) "ok" else "exit ${r.code} ${r.err}"}")
        return if (r.ok) null else r.err.ifEmpty { "could not change $FILE" }
    }

    /** Only the loglevel word changes; every other setting stays as it is. */
    internal fun change(line: String, on: Boolean): String {
        val rest = line.split(' ').filter { if (on) !it.startsWith("loglevel=") else it != WORD }
        return (if (on) listOf(WORD) + rest else rest).joinToString(" ")
    }

    private fun read(): Pair<String?, String?> {
        val r = Root.run("cat $FILE")
        if (!r.ok) return null to if (r.code == -1) "no root access" else "$FILE not found"
        val line = r.out.trim()
        return if (looksRight(line)) line to null else null to "$FILE isn't as expected, so CarPi leaves it alone"
    }

    /** One line of plain settings for the Pi, with nothing the shell would treat specially. */
    internal fun looksRight(line: String) =
        line.contains("androidboot.hardware=rpi") && line.matches(Regex("[A-Za-z0-9_=,.:/@+ -]+"))
}
