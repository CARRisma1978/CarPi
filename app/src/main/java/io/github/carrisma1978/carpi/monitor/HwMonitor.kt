package io.github.carrisma1978.carpi.monitor

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import io.github.carrisma1978.carpi.Prefs
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Reads the hardware every few seconds (Prefs.hwInterval) while the screen is on and
 * something is showing it: the widget, the overlay or the app's HW monitor panel.
 * Run by the CarPi service.
 */
object HwMonitor {
    private const val TAG = "CarPiHw"
    private var app: Context? = null
    private var handler: Handler? = null
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(HwSnapshot) -> Unit>()

    @Volatile var last: HwSnapshot? = null
        private set

    private val tick = object : Runnable {
        override fun run() {
            val ctx = app ?: return
            val prefs = Prefs(ctx)
            try {
                val interactive = ctx.getSystemService(PowerManager::class.java).isInteractive
                val wanted = listeners.isNotEmpty() || prefs.overlayOn || HwWidget.ids(ctx).isNotEmpty()
                if (interactive && wanted) {
                    val s = HwStats.read(ctx)
                    last = s
                    HwWidget.update(ctx, s)
                    main.post {
                        HwOverlay.update(ctx, s)
                        listeners.forEach { it(s) }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "read failed", e)
            }
            handler?.postDelayed(this, prefs.hwInterval.coerceIn(2, 5) * 1000L)
        }
    }

    @Synchronized
    fun start(context: Context) {
        if (handler != null) return
        app = context.applicationContext
        val t = HandlerThread("CarPiHw").apply { start() }
        handler = Handler(t.looper).apply { post(tick) }
    }

    @Synchronized
    fun stop() {
        handler?.looper?.quitSafely()
        handler = null
    }

    /**
     * Read again now (e.g. a setting changed or a widget was added). Done on the monitor's own
     * thread: called from elsewhere while a tick was running, removeCallbacks found nothing to
     * remove and a second loop started. Two loops read /proc/stat out of step, so every other
     * reading covered a short gap and the core bars dipped between updates (seen 17 Dec).
     */
    fun refreshNow() {
        handler?.let { h -> h.post { h.removeCallbacks(tick); h.post(tick) } }
    }

    fun addListener(l: (HwSnapshot) -> Unit) { listeners += l; refreshNow() }
    fun removeListener(l: (HwSnapshot) -> Unit) { listeners -= l }
}
