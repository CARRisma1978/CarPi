package io.github.carrisma1978.carpi.monitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import io.github.carrisma1978.carpi.MainActivity
import io.github.carrisma1978.carpi.R
import io.github.carrisma1978.carpi.Root
import io.github.carrisma1978.carpi.power.CarConf
import java.io.File

/**
 * Warns when the CPU gets critically hot (the Pi 4 starts slowing itself down at 80 °C),
 * whatever the fan mode. A heads-up notification that shows over other apps; it goes
 * away when the CPU has cooled to CLEAR. Runs in the CarPi service, checking every 15 s.
 */
object HotWarning {
    const val HOT = 80          // °C: warn at or above
    private const val CLEAR = 75 // °C: warning cleared below
    private const val EVERY_MS = 15_000L
    private const val CHANNEL = "carpi_hot"
    private const val ID = 80
    private const val TAG = "CarPiHot"

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    @Volatile private var showing = false

    fun start(context: Context) {
        if (thread != null) return
        val ctx = context.applicationContext
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "CPU too hot", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Warns when the Pi's CPU reaches $HOT °C"
            }
        )
        val t = HandlerThread("CarPiHot").also { it.start() }
        val h = Handler(t.looper)
        thread = t; handler = h
        h.post(object : Runnable {
            override fun run() { check(ctx); h.postDelayed(this, EVERY_MS) }
        })
    }

    fun stop() {
        thread?.quitSafely(); thread = null; handler = null
    }

    private fun readTemp(): Int? {
        val raw = runCatching { File(CarConf.TEMP_FILE).readText() }.getOrNull()
            ?: Root.run("cat ${CarConf.TEMP_FILE}").out
        return raw.trim().toIntOrNull()?.div(1000)
    }

    private fun check(ctx: Context) {
        val t = readTemp() ?: return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (t >= HOT) {
            if (!showing) Log.w(TAG, "CPU at $t °C")
            show(ctx, nm, t)
            showing = true
        } else if (showing && t < CLEAR) {
            nm.cancel(ID)
            showing = false
            Log.i(TAG, "CPU back to $t °C, warning cleared")
        }
    }

    private fun show(ctx: Context, nm: NotificationManager, t: Int) {
        val mode = CarConf.load().values["FAN_MODE"]
        val fanNote = when (mode) {
            CarConf.MODE_OFF -> "The fan is set to Off: switch it to Auto or On in CarPi → Fan & power."
            else -> "Check the fan and the air flow around the Pi."
        }
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_dim)
            .setContentTitle("CarPi is very hot: $t °C")
            .setContentText(fanNote)
            .setStyle(Notification.BigTextStyle().bigText(fanNote))
            .setContentIntent(open)
            .setOnlyAlertOnce(true)   // heads-up once; later updates just change the number
            .setOngoing(true)
            .build()
        nm.notify(ID, n)
    }
}
