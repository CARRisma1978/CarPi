package io.github.carrisma1978.carpi.startup

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.Root
import kotlin.concurrent.thread

/**
 * Storage Clean-up: Android's fstrim of the SD card's free space. Android runs it during a
 * start-up when the last one is older than `fstrim_mandatory_interval` (3 days if not set,
 * never if 0), and that start-up is then over a minute slower. This sets how often, and runs it on request.
 */
object StorageClean {
    private const val TAG = "CarPiClean"
    private const val SETTING = "fstrim_mandatory_interval"
    private const val DAY_MS = 86_400_000L
    /** Android reads this file's date at start-up as the time of the last clean-up. */
    private const val LAST_FILE = "/data/system/last-fstrim"
    private const val RUN_TIMEOUT_MS = 10 * 60_000L

    /** Android's own setting, when nothing has been chosen. */
    const val DEFAULT_DAYS = 3
    val CHOICES = listOf(DEFAULT_DAYS to "3 Days (Default)", 7 to "Week", 14 to "2 Weeks", 30 to "Month", 90 to "3 Months")
    fun label(days: Int) = CHOICES.firstOrNull { it.first == days }?.second ?: "$days Days"

    /** [days]: 0 = off, null = could not be read. [lastRun] in ms and [tookSeconds] are null if unknown. */
    data class State(val days: Int?, val lastRun: Long?, val tookSeconds: Int?)

    @Volatile var running = false
        private set
    /** Called on the main thread when a Run Now starts or ends. Set by the Boot page while it is open. */
    var onChange: (() -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())

    /** What Android is really set to. Blocking (root). */
    fun state(): State {
        val r = Root.run("settings get global $SETTING")
        val s = r.out.trim()
        val days = when {
            !r.ok -> null
            s == "null" || s.isEmpty() -> DEFAULT_DAYS
            else -> s.toLongOrNull()?.let { if (it <= 0) 0 else (it / DAY_MS).toInt().coerceAtLeast(1) }
        }
        val last = Root.run("stat -c %Y $LAST_FILE").out.trim().toLongOrNull()?.times(1000)
        return State(days, last, lastTrim()?.second)
    }

    /** [days] 0 = off. Returns null when done, or an error message. Blocking (root). */
    fun set(days: Int): String? {
        val r = Root.run(
            if (days == DEFAULT_DAYS) "settings delete global $SETTING"
            else "settings put global $SETTING ${days * DAY_MS}"
        )
        if (!r.ok) return r.err.ifEmpty { "no root access" }
        return if (state().days == days) null else "Android did not keep the setting"
    }

    /** The choice kept for Export / Import: 0 = off. */
    fun save(prefs: Prefs, days: Int) {
        prefs.putString(KEY, days.toString())
        if (days > 0) prefs.putString(KEY_ON, days.toString())
    }

    /** How often it goes back to when switched on again. */
    fun daysWhenOn(prefs: Prefs) = prefs.getString(KEY_ON, null)?.toIntOrNull()?.takeIf { it > 0 } ?: DEFAULT_DAYS

    /** After an import that holds the choice. Blocking (root). */
    fun applySaved(prefs: Prefs): String? =
        prefs.getString(KEY, null)?.toIntOrNull()?.takeIf { it in 0..365 }?.let { set(it) }

    const val KEY = "storage_clean_days"
    private const val KEY_ON = "storage_clean_days_on"

    /** Runs the clean-up in the background and says when it has finished. */
    fun run(context: Context) {
        if (running) return
        running = true
        onChange?.invoke()
        val ctx = context.applicationContext
        thread(isDaemon = true, name = "storage-clean") {
            val before = lastTrim()?.first
            // In the background, as it only returns when it has finished: the root shell is shared.
            val r = Root.run("sm fstrim </dev/null >/dev/null 2>&1 &")
            var took: Int? = null
            if (r.ok) {
                val end = System.currentTimeMillis() + RUN_TIMEOUT_MS
                while (System.currentTimeMillis() < end) {
                    Thread.sleep(2_000)
                    val now = lastTrim() ?: continue
                    if (now.first != before) { took = now.second; break }
                }
            }
            // Android only dates its own start-up runs, so date this one too: the countdown starts again.
            if (took != null) Root.run("touch $LAST_FILE")
            Log.i(TAG, "run now: ${if (took != null) "took $took s" else "failed, exit ${r.code} ${r.err}"}")
            running = false
            main.post {
                Toast.makeText(ctx, if (took != null) "Storage clean-up finished" else "Storage clean-up did not finish",
                    Toast.LENGTH_LONG).show()
                onChange?.invoke()
            }
        }
    }

    /** Android's record of the last finished clean-up: its time stamp and seconds taken. */
    private fun lastTrim(): Pair<String, Int>? {
        var stamp = ""
        var found: Pair<String, Int>? = null
        for (line in Root.run("dumpsys dropbox --print storage_trim").out.lines()) {
            if (line.contains("storage_trim (")) stamp = line.substringBefore(" storage_trim")
            // "internal <bytes> <nanoseconds>"
            else if (line.startsWith("internal ")) line.trim().split(' ').getOrNull(2)?.toLongOrNull()?.let {
                found = stamp to ((it + 500_000_000) / 1_000_000_000).toInt()
            }
        }
        return found
    }
}
