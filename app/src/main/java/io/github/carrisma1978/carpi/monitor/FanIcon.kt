package io.github.carrisma1978.carpi.monitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import io.github.carrisma1978.carpi.MainActivity
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.R
import io.github.carrisma1978.carpi.Root
import io.github.carrisma1978.carpi.power.CarConf
import java.io.File

/**
 * A fan symbol in the status bar while the fan (OUT1) runs: a silent notification, posted
 * when the fan switches on and removed when it switches off. Android's System icons list
 * can't hold an app's icon, so this is how it gets there. Checked every 3 s in the CarPi service.
 */
object FanIcon {
    private const val EVERY_MS = 3_000L
    // Normal importance (no sound): Android 12+ shows no status bar icon for silent (low) ones.
    // A channel's importance can't be raised once made, so this is a new id; the old one is deleted.
    private const val CHANNEL = "carpi_fan_icon"
    private const val OLD_CHANNEL = "carpi_fan"
    private const val ID = 81

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    @Volatile private var showing = false

    fun start(context: Context) {
        if (thread != null) return
        val ctx = context.applicationContext
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel(OLD_CHANNEL)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Fan running", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A fan symbol in the status bar while the fan runs"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
        )
        val t = HandlerThread("CarPiFanIcon").also { it.start() }
        val h = Handler(t.looper)
        thread = t; handler = h
        h.post(object : Runnable {
            override fun run() { check(ctx); h.postDelayed(this, EVERY_MS) }
        })
    }

    fun stop(context: Context) {
        thread?.quitSafely(); thread = null; handler = null
        context.getSystemService(NotificationManager::class.java).cancel(ID)
        showing = false
    }

    /** Checks now (the switch on the HW Monitor page was changed). */
    fun refresh(context: Context) {
        val ctx = context.applicationContext
        handler?.post { check(ctx) }
    }

    private fun read(path: String): String =
        runCatching { File(path).readText() }.getOrNull() ?: Root.run("cat $path").out

    private fun check(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val on = Prefs(ctx).fanIconOn && read(CarConf.FAN_GPIO).trim() == "1"
        if (!on) {
            if (showing) { nm.cancel(ID); showing = false }
            return
        }
        val temp = read(CarConf.TEMP_FILE).trim().toIntOrNull()?.div(1000)
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_fan)
            .setContentTitle(if (temp != null) "Fan running · $temp °C" else "Fan running")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .build()
        nm.notify(ID, n)
        showing = true
    }
}
