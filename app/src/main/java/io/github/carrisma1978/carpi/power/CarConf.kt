package io.github.carrisma1978.carpi.power

import io.github.carrisma1978.carpi.Root

/**
 * The settings file read by carpihat_ign.sh: /data/adb/carpi/carpi.conf (key=value, LF).
 * Ranges and defaults here must match the script's (scripts/carpihat_ign.sh).
 */
object CarConf {
    const val PATH = "/data/adb/carpi/carpi.conf"
    const val SCRIPT = "/data/adb/service.d/carpihat_ign.sh"
    const val TEMP_FILE = "/sys/class/thermal/thermal_zone0/temp"
    const val FAN_GPIO = "/sys/class/gpio/gpio534/value"   // OUT1
    const val IGN_GPIO = "/sys/class/gpio/gpio524/value"
    const val AMP_GPIO = "/sys/class/gpio/gpio539/value"   // OUT0, amp remote

    class Setting(
        val key: String, val label: String, val unit: String, val hint: String,
        val default: Int, val min: Int, val max: Int, val step: Int,
    )

    val SETTINGS = listOf(
        Setting("FAN_ON", "Fan On at", "°C", "Fan starts at or above this CPU temperature", 50, 30, 85, 1),
        Setting("FAN_OFF", "Fan Off Below", "°C", "Fan stops below this (must be lower than Fan On)", 40, 25, 80, 1),
        Setting("FAN_MIN_RUN", "Fan Minimum Run", "s", "Once started, the fan runs at least this long", 120, 0, 600, 10),
        Setting("FAN_CHECK", "Fan Check Every", "s", "Time between temperature checks", 15, 5, 120, 5),
        Setting("DELAY", "Shutdown Delay", "s", "Ignition off this long before Android shuts down", 10, 5, 120, 1),
        Setting("POLL", "Ignition Check Every", "s", "Time between ignition checks", 2, 1, 10, 1),
        // Shown as the Off / On / Auto buttons, not as a +/- row.
        Setting("FAN_MODE", "Fan", "", "0 off, 1 always on, 2 auto", 2, 0, 2, 1),
        // The switch on the Display page (PickerFix).
        Setting("PICKER_FIX", "Wallpaper Picker Fix", "", "0 off, 1 on", 0, 0, 1, 1),
    )

    /** Settings without a +/- row on the Fan & Power page. */
    val NO_ROW = setOf("FAN_MODE", "PICKER_FIX")

    const val MODE_OFF = 0
    const val MODE_ON = 1
    const val MODE_AUTO = 2
    /** Settings only used when the fan is in Auto: greyed out in Off and On. */
    val AUTO_ONLY = setOf("FAN_ON", "FAN_OFF", "FAN_MIN_RUN", "FAN_CHECK")
    /** Created through root by Test fan; the script runs the fan 10 s and deletes it. */
    const val FAN_TEST = "/data/adb/carpi/fan_test"

    fun defaults(): Map<String, Int> = SETTINGS.associate { it.key to it.default }

    /** Returns an error message, or null if the values are fine. */
    fun validate(v: Map<String, Int>): String? {
        for (s in SETTINGS) {
            val x = v[s.key] ?: return "${s.label} is missing"
            if (x < s.min || x > s.max) return "${s.label} must be ${s.min}–${s.max} ${s.unit}"
        }
        if (v.getValue("FAN_OFF") >= v.getValue("FAN_ON")) return "Fan Off must be lower than Fan On"
        return null
    }

    /** Reads the file through root. Unknown/bad lines are ignored; missing keys get defaults. */
    fun load(): Loaded {
        val r = Root.run("cat $PATH")
        val values = defaults().toMutableMap()
        if (!r.ok) return Loaded(values, exists = false)
        for (line in r.out.lineSequence()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) continue
            val k = t.substringBefore('=').trim()
            val n = t.substringAfter('=', "").trim().toIntOrNull() ?: continue
            val s = SETTINGS.firstOrNull { it.key == k } ?: continue
            if (n in s.min..s.max) values[k] = n
        }
        return Loaded(values, exists = true)
    }

    class Loaded(val values: Map<String, Int>, val exists: Boolean)

    /** Writes the file through root: temp file, keep a .bak, then mv. Returns an error or null. */
    fun save(v: Map<String, Int>): String? {
        validate(v)?.let { return it }
        val body = buildString {
            append("# CarPi settings, read by carpihat_ign.sh. Edit in the CarPi app.\n")
            for (s in SETTINGS.sortedBy { ORDER.indexOf(it.key) }) append("${s.key}=${v.getValue(s.key)}\n")
        }
        val r = Root.run(
            "mkdir -p /data/adb/carpi && chmod 700 /data/adb/carpi",
            "cat > $PATH.tmp <<'CARPI_EOF'\n${body}CARPI_EOF",
            "[ -f $PATH ] && cp -p $PATH $PATH.bak",
            "mv $PATH.tmp $PATH && chmod 600 $PATH && echo SAVED",
        )
        return if (r.out.contains("SAVED")) null else "Could not save (${r.err.ifEmpty { "exit ${r.code}" }})"
    }

    /** Same order as the script writes its defaults. */
    private val ORDER = listOf("DELAY", "POLL", "FAN_ON", "FAN_OFF", "FAN_MIN_RUN", "FAN_CHECK", "FAN_MODE", "PICKER_FIX")

    /** Asks the script for a 10 s fan run. Returns an error or null. */
    fun testFan(): String? {
        val r = Root.run("touch $FAN_TEST && echo OK")
        return if (r.out.contains("OK")) null else "Could not start the test (${r.err.ifEmpty { "exit ${r.code}" }})"
    }

    /**
     * scriptMd5: md5 of the installed script, or null if there is none.
     * scriptRunning: the script's loop is running.
     */
    class Status(
        val scriptMd5: String?, val scriptRunning: Boolean,
        val cpuTemp: Int?, val fanOn: Boolean?, val ampOn: Boolean?, val ignitionOn: Boolean?,
    )

    /** One root call for everything shown live on the panel. */
    fun status(): Status {
        val r = Root.run(
            "echo H=\$(md5sum $SCRIPT 2>/dev/null | cut -d' ' -f1)",
            "echo R=\$(pgrep -f carpihat_ign.sh | head -n 1)",
            "echo T=\$(cat $TEMP_FILE)",
            "echo F=\$(cat $FAN_GPIO)",
            "echo I=\$(cat $IGN_GPIO)",
            "echo A=\$(cat $AMP_GPIO)",
        )
        val m = r.out.lineSequence().mapNotNull {
            val i = it.indexOf('='); if (i > 0) it.substring(0, i) to it.substring(i + 1).trim() else null
        }.toMap()
        return Status(
            scriptMd5 = m["H"]?.ifEmpty { null },
            scriptRunning = !m["R"].isNullOrEmpty(),
            cpuTemp = m["T"]?.toIntOrNull()?.div(1000),
            fanOn = m["F"]?.let { if (it.isEmpty()) null else it == "1" },
            ampOn = m["A"]?.let { if (it.isEmpty()) null else it == "1" },
            ignitionOn = m["I"]?.let { if (it.isEmpty()) null else it == "1" },
        )
    }
}
