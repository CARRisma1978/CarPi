package io.github.carrisma1978.carpi

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.carrisma1978.carpi.display.Backlight
import io.github.carrisma1978.carpi.display.Dimmer
import io.github.carrisma1978.carpi.startup.BootApps
import io.github.carrisma1978.carpi.startup.StartupSound
import kotlin.concurrent.thread

/**
 * At boot: the screen starts at its own brightness (it is powered from ACC), so set the
 * brightness CarPi wants. Retries for a while in case the screen's USB link is not up yet.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        // After an app update the service was stopped: just start it again.
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) { CarPiService.start(ctx); return }
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        CarPiService.start(ctx)
        StartupSound.onBoot(ctx)
        // Start-up apps: copy when each app started, before Android's in-memory event log
        // is overwritten (CarPiService keeps the process alive for this wait).
        thread(isDaemon = true, name = "boot-starts") {
            Thread.sleep(120_000)
            try { BootApps.recordStarts(ctx) } catch (e: Exception) { Log.w(TAG, "start times: ${e.message}") }
        }
        val prefs = Prefs(ctx)
        val target = Dimmer.target(prefs)
        val pending = goAsync()
        thread {
            try {
                for (attempt in 1..6) {
                    val err = Backlight.set(ctx, target)
                    if (err == null) { Log.i(TAG, "brightness set to $target % at boot"); break }
                    Log.w(TAG, "boot attempt $attempt: $err")
                    Thread.sleep(1500)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object { const val TAG = "CarPiBoot" }
}
