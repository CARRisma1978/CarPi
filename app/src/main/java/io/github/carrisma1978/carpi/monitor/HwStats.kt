package io.github.carrisma1978.carpi.monitor

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import io.github.carrisma1978.carpi.Root
import io.github.carrisma1978.carpi.power.CarConf

/** One reading of the Pi's hardware state. Null = could not be read. */
data class HwSnapshot(
    val tempC: Float?,
    val cores: List<Int>,          // percent per core
    val ramUsedMb: Long,
    val ramTotalMb: Long,
    val sdUsedGb: Float,
    val sdTotalGb: Float,
    val fanOn: Boolean?,
    val throttleNow: Int,          // vcgencmd get_throttled bits 0–3 (now)
    val throttleEver: Int,         // bits 16–19 (since boot), shifted down to 0–3
) {
    val ramPercent get() = if (ramTotalMb > 0) (ramUsedMb * 100 / ramTotalMb).toInt() else 0
    val sdPercent get() = if (sdTotalGb > 0) (sdUsedGb * 100 / sdTotalGb).toInt() else 0

    companion object {
        /** Text for throttle bits (0 under-voltage, 1 frequency capped, 2 throttled, 3 soft temp limit). */
        fun throttleText(bits: Int): String = listOfNotNull(
            "Under-voltage".takeIf { bits and 1 != 0 },
            "Frequency capped".takeIf { bits and 2 != 0 },
            "Throttled".takeIf { bits and 4 != 0 },
            "Temperature limit".takeIf { bits and 8 != 0 },
        ).joinToString(", ")
    }
}

/** Reads the Pi's state. /proc/stat and vcgencmd need root on Android. */
object HwStats {
    private var prevCpu: List<LongArray>? = null

    @Synchronized
    fun read(context: Context): HwSnapshot {
        var raw = readRoot()
        if (prevCpu == null) {          // first call: need two readings for CPU use
            prevCpu = cpuTimes(raw)
            Thread.sleep(500)
            raw = readRoot()
        }
        val now = cpuTimes(raw)
        val prev = prevCpu
        val cores = now.mapIndexed { i, t ->
            val p = prev?.getOrNull(i) ?: return@mapIndexed 0
            val total = t[0] - p[0]
            val idle = t[1] - p[1]
            if (total <= 0) 0 else ((total - idle) * 100 / total).toInt().coerceIn(0, 100)
        }
        if (now.isNotEmpty()) prevCpu = now

        val temp = value(raw, "T=")?.toFloatOrNull()?.div(1000f)
        val fan = value(raw, "F=")?.let { if (it.isEmpty()) null else it == "1" }
        val throttled = value(raw, "throttled=")?.removePrefix("0x")?.toLongOrNull(16)?.toInt() ?: 0

        val mi = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        val sd = StatFs(Environment.getDataDirectory().path)
        val gb = 1024f * 1024f * 1024f

        return HwSnapshot(
            tempC = temp,
            cores = cores,
            ramUsedMb = (mi.totalMem - mi.availMem) / (1024 * 1024),
            ramTotalMb = mi.totalMem / (1024 * 1024),
            sdUsedGb = (sd.totalBytes - sd.availableBytes) / gb,
            sdTotalGb = sd.totalBytes / gb,
            fanOn = fan,
            throttleNow = throttled and 0xF,
            throttleEver = (throttled shr 16) and 0xF,
        )
    }

    private fun readRoot(): String = Root.run(
        "grep '^cpu[0-9]' /proc/stat; " +
            "echo T=$(cat /sys/class/thermal/thermal_zone0/temp 2>/dev/null); " +
            "echo F=$(cat ${CarConf.FAN_GPIO} 2>/dev/null); " +
            "vcgencmd get_throttled 2>/dev/null; true"
    ).out

    /** [total, idle] per core from "cpuN user nice system idle iowait irq softirq steal". */
    private fun cpuTimes(raw: String): List<LongArray> = raw.lineSequence()
        .filter { it.startsWith("cpu") }
        .map { line ->
            val f = line.trim().split(Regex("\\s+")).drop(1).take(8).map { it.toLongOrNull() ?: 0L }
            longArrayOf(f.sum(), f.getOrElse(3) { 0L } + f.getOrElse(4) { 0L })
        }.toList()

    private fun value(raw: String, prefix: String) =
        raw.lineSequence().firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.trim()
}
