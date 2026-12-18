package io.github.carrisma1978.carpi.swc

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import io.github.carrisma1978.carpi.Prefs
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.abs

/**
 * Turns the RP2040's voltage stream into button presses: nearest learned level within
 * SwcConfig.TOLERANCE, 2 matching readings in a row (~65 ms) to count, short press on
 * release, long press at LONG_MS (or repeat the short action while held). Run by the CarPi service.
 */
object SwcEngine {
    data class Live(val connected: Boolean, val volts: Float?, val button: String?, val lastAction: String = "")

    private const val IDLE = -1
    private const val UNKNOWN = -2
    private const val LONG_MS = 600L
    private const val REPEAT_MS = 200L
    private const val ACTION_PERMISSION = "io.github.carrisma1978.carpi.action.SWC_USB_PERMISSION"

    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var serial: SwcSerial? = null
    private val listeners = CopyOnWriteArraySet<(Live) -> Unit>()

    /** True while a button is being learned: readings shown, no actions run. */
    @Volatile var paused = false

    private var buttons: List<SwcButton> = emptyList()
    private var idle = -1f
    private var candidate = Int.MIN_VALUE
    private var candidateCount = 0
    private var current = IDLE
    private var longFired = false
    private var lastVolts: Float? = null


    fun start(context: Context) {
        if (app != null) return
        val ctx = context.applicationContext
        app = ctx
        reload()
        serial = SwcSerial(ctx, { v -> main.post { onVolts(v) } }, { open -> main.post { onConnection(open) } })
        val f = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_PERMISSION)
        }
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                main.postDelayed({
                    tryOpen()
                    // Refresh the panel's status now that Android's device list is up to date.
                    listeners.forEach { it(Live(isConnected, if (isConnected) lastVolts else null, null, lastAction)) }
                }, 500)
            }
        }
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED)
        else ctx.registerReceiver(r, f)
        main.post(retry)
    }

    // Retry every 5 s in case the board was plugged in before the service started.
    private val retry = object : Runnable {
        override fun run() { tryOpen(); main.postDelayed(this, 5000) }
    }

    private fun tryOpen() { serial?.takeIf { !it.isOpen }?.open() }

    val isConnected get() = serial?.isOpen == true
    val isPlugged get() = serial?.findDevice() != null

    /** Asks Android for permission to use the board (a dialog appears). */
    fun requestPermission(context: Context) {
        val dev = serial?.findDevice() ?: return
        val usb = context.getSystemService(UsbManager::class.java)
        val pi = PendingIntent.getBroadcast(context, 0, Intent(ACTION_PERMISSION).setPackage(context.packageName),
            PendingIntent.FLAG_MUTABLE)
        usb.requestPermission(dev, pi)
    }

    /** Settings changed in the app. */
    fun reload() {
        val ctx = app ?: return
        val prefs = Prefs(ctx)
        buttons = SwcConfig.load(prefs)
        idle = SwcConfig.idleVolts(prefs)
    }

    fun addListener(l: (Live) -> Unit) {
        listeners += l
        main.post { l(Live(isConnected, lastVolts, null, lastAction)) }
    }
    fun removeListener(l: (Live) -> Unit) { listeners -= l }

    private fun onConnection(open: Boolean) {
        if (!open) { release(); current = IDLE; lastVolts = null }
        listeners.forEach { it(Live(open, null, null, lastAction)) }
    }

    private fun classify(v: Float): Int {
        var best = UNKNOWN
        var bestDist = SwcConfig.TOLERANCE
        if (idle >= 0 && abs(v - idle) <= bestDist) { best = IDLE; bestDist = abs(v - idle) }
        buttons.forEachIndexed { i, b ->
            if (b.learned && abs(v - b.volts) <= bestDist) { best = i; bestDist = abs(v - b.volts) }
        }
        // No-button level not learned yet: anything well above every button counts as idle.
        if (best == UNKNOWN && idle < 0) {
            val top = buttons.filter { it.learned }.maxOfOrNull { it.volts } ?: 0f
            if (v > top + 0.3f) best = IDLE
        }
        return best
    }

    private fun onVolts(v: Float) {
        lastVolts = v
        val c = classify(v)
        if (c == candidate) candidateCount++ else { candidate = c; candidateCount = 1 }
        if (candidateCount >= 2 && candidate != UNKNOWN && candidate != current) {
            release()
            current = candidate
            if (current >= 0) press()
        }
        val name = if (current >= 0) buttons.getOrNull(current)?.name else null
        val live = Live(true, v, name, lastAction)
        listeners.forEach { it(live) }
    }

    private fun press() {
        longFired = false
        val b = buttons.getOrNull(current) ?: return
        if (b.long != SwcAction.NONE) main.postDelayed(longPress, LONG_MS)
    }

    private val longPress = Runnable {
        val b = buttons.getOrNull(current) ?: return@Runnable
        longFired = true
        if (b.long == SwcAction.REPEAT) main.post(repeat) else act(b, b.long, b.longApp, "long")
    }

    private val repeat = object : Runnable {
        override fun run() {
            val b = buttons.getOrNull(current) ?: return
            act(b, b.short, b.shortApp, "held")
            main.postDelayed(this, REPEAT_MS)
        }
    }

    /** The button was let go: short press if the long press didn't happen. */
    private fun release() {
        main.removeCallbacks(longPress)
        main.removeCallbacks(repeat)
        val b = buttons.getOrNull(current)
        if (current >= 0 && b != null && !longFired) act(b, b.short, b.shortApp, "short")
        longFired = false
    }

    private fun act(b: SwcButton, a: SwcAction, appPkg: String, kind: String) {
        if (paused || a == SwcAction.NONE) return
        val ctx = app ?: return
        lastAction = "${b.name} $kind → ${a.label.removeSuffix("…")}"
        // While CarPi itself is on screen the buttons are only shown, not acted on.
        if (appInFront) { lastAction += " (not run while CarPi is open)"; return }
        SwcActions.run(ctx, a, appPkg)
    }

    /** Set by MainActivity: true while CarPi is the app on screen. */
    @Volatile var appInFront = false

    /** Last action run, for the panel. */
    @Volatile private var lastAction: String = ""
}
