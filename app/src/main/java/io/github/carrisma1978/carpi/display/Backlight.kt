package io.github.carrisma1978.carpi.display

import android.content.Context
import io.github.carrisma1978.carpi.Root
import java.io.File

/**
 * Backlight of the Waveshare 7HP-CAPQLED (Rev4.1), set over USB through its touch
 * controller (0eef:0005, "WaveShare WS170120"): one 38-byte message written to its hidraw
 * node, `04 aa 01 00 00 00 PP 00..00`, PP = brightness 0-100 %. It cannot be read back.
 * Protocol from github.com/rotdrop/waveshare-ws170120-brightness; tested on the Pi 15 Dec 2026.
 */
object Backlight {
    // The screen only takes multiples of 10 (tested 18 Dec): 10, 20 ... 100 are its ten real
    // levels; 0 switches the backlight off, and any other value (1-9, 15, 25, 55...) is taken
    // as invalid and gives full brightness. CarPi shows them as Level 1-10.
    const val MIN = 10
    const val MAX = 100
    const val STEP = 10
    private const val LENGTH = 38

    /** Nearest level the screen accepts (10, 20 ... 100). */
    fun snap(percent: Int) = ((percent + STEP / 2) / STEP * STEP).coerceIn(MIN, MAX)

    /** Sets the brightness. Blocking (root): call off the main thread. Returns an error or null. */
    fun set(context: Context, percent: Int): String? {
        val p = snap(percent)
        val msg = ByteArray(LENGTH).also {
            it[0] = 0x04; it[1] = 0xaa.toByte(); it[2] = 0x01; it[6] = p.toByte()
        }
        val file = File(context.cacheDir, "backlight.bin")
        file.writeBytes(msg)
        // Find the screen by its USB id, never by hidraw number (other HID devices may come first).
        val r = Root.run(
            "dev=; for h in /sys/class/hidraw/hidraw*; do " +
                "grep -q 'HID_ID=0003:00000EEF:00000005' \$h/device/uevent 2>/dev/null && dev=/dev/\${h##*/} && break; done",
            "if [ -z \"\$dev\" ]; then echo NODEV; " +
                "else dd if=${file.absolutePath} of=\$dev bs=$LENGTH count=1 2>/dev/null && echo SENT; fi",
        )
        return when {
            r.out.contains("SENT") -> null
            r.out.contains("NODEV") -> "Screen's USB touch/backlight connection not found"
            else -> "Could not set the brightness (${r.err.ifEmpty { "exit ${r.code}" }})"
        }
    }
}
