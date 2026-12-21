package io.github.carrisma1978.carpi.startup

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import io.github.carrisma1978.carpi.Root
import java.io.File

/**
 * Start-up apps: which apps Android starts at boot through their boot receivers
 * (BOOT_COMPLETED and friends). Unticking an app disables only those receivers with root
 * (`pm disable`), never the app; ticking puts them back (`pm default-state`).
 * What CarPi disabled is recorded in [RECORD], so an imported settings file can undo exactly
 * that and nothing else.
 */
object BootApps {
    private const val TAG = "CarPiBootApps"
    const val RECORD = "/data/adb/carpi/boot_apps.conf"
    private const val STARTS_FILE = "boot_starts.txt"

    private val BOOT_ACTIONS = listOf(
        Intent.ACTION_BOOT_COMPLETED,
        Intent.ACTION_LOCKED_BOOT_COMPLETED,
        "android.intent.action.QUICKBOOT_POWERON",
    )

    /** Other jobs a boot receiver may also do: they stop too when it is disabled. */
    private val ALSO: List<Pair<Intent, String>> = listOf(
        Intent(Intent.ACTION_MEDIA_MOUNTED, Uri.parse("file:///storage/0000-0000")) to "USB stick or SD card plugged in",
        Intent(Intent.ACTION_MEDIA_BUTTON) to "media buttons",
        Intent(Intent.ACTION_SHUTDOWN) to "shutdown",
        Intent("android.hardware.usb.action.USB_DEVICE_ATTACHED") to "USB device plugged in",
        Intent("android.bluetooth.device.action.ACL_CONNECTED") to "Bluetooth device connecting",
        Intent("android.net.conn.CONNECTIVITY_CHANGE") to "network changes",
        Intent(Intent.ACTION_PACKAGE_REPLACED, Uri.parse("package:x")) to "apps installed or updated",
        Intent(Intent.ACTION_TIME_CHANGED) to "clock changes",
        Intent(Intent.ACTION_TIMEZONE_CHANGED) to "time zone changes",
        Intent(Intent.ACTION_LOCALE_CHANGED) to "language changes",
        Intent(Intent.ACTION_USER_UNLOCKED) to "phone unlocked",
    )

    /** Amber line under the app: why switching it off is not a good idea. */
    private val WARNINGS = mapOf(
        "com.topjohnwu.magisk" to "Root access: CarPi's fan, amp, dimming and other root features need this",
        "com.google.android.gms" to "Google Play services: Maps, location and sign-in may stop working",
        "com.google.android.gsf" to "Google services framework: Play services depends on it",
        "com.google.android.googlequicksearchbox" to "\"Hey Google\" and voice commands may stop working",
        "com.google.android.tts" to "Spoken directions in Google Maps may stop working",
        "com.maxmpz.audioplayer" to "Poweramp may not spot new music on the USB stick until opened",
        "com.android.vending" to "Play Store: apps won't update in the background",
        "io.github.carrisma1978.carpiradio" to "Part of the CarPi system: may not start or reconnect by itself",
        "io.github.carrisma1978.carpibtmusic" to "Part of the CarPi system: may not start or reconnect by itself",
        "io.github.carrisma1978.carpilink" to "Part of the CarPi system: may not start or reconnect by itself",
        "com.android.bluetooth" to "Bluetooth: phone audio and calls may not connect",
        "marto.rtl_tcp_andro" to "Radio dongle driver: DAB/FM may not start",
    )
    const val SYSTEM_WARNING = "System component: disabling may stop Android working properly"

    private val SYSTEM_EXACT = setOf(
        "android", "com.android.systemui", "com.android.settings", "com.android.phone",
        "com.android.inputmethod.latin", "com.android.launcher3", "com.android.permissioncontroller",
        "com.android.shell", "com.android.se", "com.android.keychain", "org.lineageos.lineageparts",
        "org.lineageos.settingsconfig", "com.konstakang.settings.device", "org.protonaosp.deviceconfig",
        "com.android.managedprovisioning", "com.android.packageinstaller", "com.android.externalstorage",
        "com.android.statementservice", "com.android.rkpdapp", "com.android.photopicker",
        "com.android.bluetooth",
    )
    private val SYSTEM_PREFIX = listOf("com.android.providers.", "com.android.networkstack")

    /** Android's calendar store: a provider package, but its boot receiver is safe to switch off. */
    private val NOT_SYSTEM = setOf("com.android.providers.calendar")

    fun isSystem(pkg: String) = pkg !in NOT_SYSTEM &&
        (pkg in SYSTEM_EXACT || SYSTEM_PREFIX.any { pkg.startsWith(it) })

    class Receiver(val cn: ComponentName, val on: Boolean, val explicitOff: Boolean)

    class App(
        val pkg: String,
        val label: String,
        val icon: Drawable?,
        val system: Boolean,
        val locked: Boolean,
        val warning: String?,
        val also: List<String>,
        var receivers: List<Receiver>,
        /** Has a widget on the home screen: the launcher starts the app for it whatever its boot receivers do. */
        val hasWidget: Boolean = false,
    ) {
        /** Ticked: at least one of its boot receivers still runs. */
        val on get() = receivers.any { it.on }
    }

    private fun flags() = PackageManager.MATCH_DISABLED_COMPONENTS or
        PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE

    /** Every app (not switched off itself) that has a boot receiver. Call off the main thread. */
    fun list(ctx: Context): List<App> {
        val pm = ctx.packageManager
        val byPkg = linkedMapOf<String, MutableMap<ComponentName, Receiver>>()
        for (a in BOOT_ACTIONS) {
            @Suppress("DEPRECATION")
            for (ri in pm.queryBroadcastReceivers(Intent(a), flags())) {
                val ai = ri.activityInfo ?: continue
                if (!ai.applicationInfo.enabled) continue   // the whole app is switched off (debloat)
                val cn = ComponentName(ai.packageName, ai.name)
                val setting = try { pm.getComponentEnabledSetting(cn) } catch (_: Exception) { continue }
                val on = when (setting) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> ai.enabled
                    else -> false
                }
                val off = setting == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                    setting == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                byPkg.getOrPut(ai.packageName) { linkedMapOf() }[cn] = Receiver(cn, on, off)
            }
        }
        // Which other jobs each receiver does.
        val alsoBy = mutableMapOf<ComponentName, MutableList<String>>()
        for ((intent, what) in ALSO) {
            @Suppress("DEPRECATION")
            val found = try { pm.queryBroadcastReceivers(intent, flags()) } catch (_: Exception) { emptyList() }
            for (ri in found) {
                val ai = ri.activityInfo ?: continue
                val cn = ComponentName(ai.packageName, ai.name)
                alsoBy.getOrPut(cn) { mutableListOf() }.let { if (what !in it) it += what }
            }
        }
        val own = ctx.packageName
        val widgets = widgetPackages()
        return byPkg.mapNotNull { (pkg, recs) ->
            val list = recs.values.toList()
            // Never ran and nobody switched it off: nothing to choose.
            if (list.none { it.on || it.explicitOff }) return@mapNotNull null
            val ai = try { pm.getApplicationInfo(pkg, 0) } catch (_: Exception) { null }
            val label = ai?.let { pm.getApplicationLabel(it).toString() } ?: pkg
            val icon = ai?.let { try { pm.getApplicationIcon(it) } catch (_: Exception) { null } }
            val system = isSystem(pkg)
            val also = list.flatMap { alsoBy[it.cn].orEmpty() }.distinct()
            App(pkg, label, icon, system, pkg == own,
                if (system) SYSTEM_WARNING else WARNINGS[pkg], also, list, pkg in widgets)
        }.sortedBy { it.label.lowercase() }
    }

    /** Apps with a widget placed on the home screen (root: the "Widgets:" part of dumpsys appwidget). */
    private fun widgetPackages(): Set<String> {
        val r = Root.run("dumpsys appwidget")
        if (!r.ok) return emptySet()
        val out = mutableSetOf<String>()
        var inWidgets = false
        for (line in r.out.lines()) {
            if (line.isNotEmpty() && !line[0].isWhitespace()) inWidgets = line.startsWith("Widgets:")
            if (!inWidgets) continue
            val t = line.trim()
            if (t.startsWith("provider=")) {
                t.substringAfter("cmp:ComponentInfo{", "").substringBefore('/', "")
                    .takeIf { it.isNotEmpty() }?.let { out += it }
            }
        }
        return out
    }

    /** Refreshes [app]'s receivers after a change. */
    fun refresh(ctx: Context, app: App) {
        val pm = ctx.packageManager
        app.receivers = app.receivers.map { r ->
            val s = try { pm.getComponentEnabledSetting(r.cn) } catch (_: Exception) { PackageManager.COMPONENT_ENABLED_STATE_DEFAULT }
            val manifest = try { pm.getReceiverInfo(r.cn, flags()).enabled } catch (_: Exception) { r.on }
            Receiver(r.cn,
                when (s) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> manifest
                    else -> false
                },
                s == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                    s == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER)
        }
    }

    /** Ticks (on) or unticks [app]. Returns an error, or null. Call off the main thread. */
    fun setOn(ctx: Context, app: App, on: Boolean): String? {
        if (app.locked) return "CarPi's own start-up can't be switched off"
        val record = readRecord().toMutableSet()
        val cmds = if (on) {
            val targets = app.receivers.filter { it.explicitOff }
            record.removeAll(targets.map { it.cn.flattenToString() }.toSet())
            targets.map { "pm default-state --user 0 '${it.cn.flattenToString()}'" }
        } else {
            val targets = app.receivers.filter { it.on }
            record.addAll(targets.map { it.cn.flattenToString() })
            targets.map { "pm disable --user 0 '${it.cn.flattenToString()}'" }
        }
        var err: String? = null
        for (c in cmds) {
            val r = Root.run(c)
            if (!r.ok) { err = r.err.ifEmpty { r.out }.ifEmpty { "root command failed" }; break }
        }
        writeRecord(record)?.let { if (err == null) err = it }
        refresh(ctx, app)
        Log.i(TAG, "${app.pkg} ${if (on) "allowed" else "blocked"} at boot${err?.let { ": $it" } ?: ""}")
        return err
    }

    /** What CarPi has switched off ("package/class" each). Root. */
    fun readRecord(): Set<String> {
        val r = Root.run("cat $RECORD 2>/dev/null")
        return r.out.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") && '/' in it }.toSet()
    }

    private fun writeRecord(items: Set<String>): String? {
        val body = items.sorted().joinToString("\n")
        val r = Root.run(
            "mkdir -p /data/adb/carpi",
            "cat > $RECORD.tmp <<'CARPI_EOF'\n# Boot receivers switched off by CarPi (Start-up apps), one package/class per line\n$body\nCARPI_EOF",
            "mv -f $RECORD.tmp $RECORD",
        )
        return if (r.ok) null else "could not save $RECORD"
    }

    /**
     * Settings import: switches off exactly [wanted] and puts back what CarPi switched off
     * before but is not in it. Returns how many changed.
     */
    fun applyImported(ctx: Context, wanted: Set<String>): Int {
        val pm = ctx.packageManager
        var n = 0
        val old = readRecord()
        val now = mutableSetOf<String>()
        for (s in old - wanted) {
            if (Root.run("pm default-state --user 0 '$s'").ok) n++
        }
        for (s in wanted) {
            val cn = ComponentName.unflattenFromString(s) ?: continue
            val exists = try { pm.getReceiverInfo(cn, flags()); true } catch (_: Exception) { false }
            if (!exists) continue
            if (Root.run("pm disable --user 0 '$s'").ok) { now += s; n++ }
        }
        writeRecord(now)
        return n
    }

    // ----- start times at the last start-up -----

    class Starts(val homeAt: Double, val after: Map<String, Double>) {
        /** Apps started in the first minute after the home screen showed. */
        val firstMinute get() = after.values.count { it in 0.0..60.0 }
    }

    /**
     * Saves when each app started at this start-up, from Android's event log (kept in memory
     * only, so it is copied soon after start-up). Root; call off the main thread.
     * Returns false if the log no longer holds this start-up.
     */
    fun recordStarts(ctx: Context): Boolean {
        val r = Root.run("logcat -d -b events -v monotonic -s am_proc_start wm_boot_animation_done", timeoutMs = 20_000)
        if (!r.ok) return false
        var home = -1.0
        val first = linkedMapOf<String, Double>()
        for (line in r.out.lines()) {
            val t = line.trim().substringBefore(' ').toDoubleOrNull() ?: continue
            when {
                "wm_boot_animation_done:" in line -> if (home < 0) home = t
                "am_proc_start:" in line -> {
                    val inside = line.substringAfter('[', "").substringBeforeLast(']', "")
                    val f = inside.split(',', limit = 6)
                    if (f.size < 6) continue
                    val comp = f[5].trim()
                    val pkg = when {
                        comp.startsWith("{") && '/' in comp -> comp.removePrefix("{").substringBefore('/')
                        comp.isNotEmpty() && '/' !in comp -> comp
                        else -> f[3].substringBefore(':')
                    }
                    if (pkg.isNotEmpty() && pkg !in first) first[pkg] = t
                }
            }
        }
        if (home < 0) return false
        val text = buildString {
            append("boot=${bootId()}\n")
            append("home=$home\n")
            for ((p, t) in first) append("$p=${"%.1f".format(java.util.Locale.ROOT, t - home)}\n")
        }
        File(ctx.filesDir, STARTS_FILE).writeText(text)
        Log.i(TAG, "start times saved: home screen at $home s, ${first.size} apps")
        return true
    }

    /** The saved start times, or null if there are none. */
    fun starts(ctx: Context): Starts? {
        val f = File(ctx.filesDir, STARTS_FILE)
        if (!f.exists()) return null
        var home = -1.0
        val after = mutableMapOf<String, Double>()
        for (line in f.readLines()) {
            val k = line.substringBefore('=', ""); val v = line.substringAfter('=', "")
            when (k) {
                "", "boot" -> {}
                "home" -> home = v.toDoubleOrNull() ?: -1.0
                else -> v.toDoubleOrNull()?.let { after[k] = it }
            }
        }
        return if (home < 0) null else Starts(home, after)
    }

    /** True if the saved times are from an earlier start-up than this one. */
    fun startsAreOld(ctx: Context): Boolean {
        val f = File(ctx.filesDir, STARTS_FILE)
        if (!f.exists()) return true
        val boot = f.readLines().firstOrNull { it.startsWith("boot=") }?.substringAfter('=') ?: return true
        return boot != bootId()
    }

    /** Changes at every start-up (the clock can't be used: the RTC has no battery). */
    private fun bootId(): String = try {
        File("/proc/sys/kernel/random/boot_id").readText().trim()
    } catch (_: Exception) { (System.currentTimeMillis() - SystemClock.elapsedRealtime()).toString() }
}
