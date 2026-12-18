package io.github.carrisma1978.carpi.night

import android.content.Context
import android.util.Log
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.Root
import io.github.carrisma1978.carpi.display.Dimmer
import java.util.concurrent.Executors

/**
 * Headlight (ILLUM) actions. The CarPiHAT script reports the lights once they have been
 * steady for 3 s; each chosen action is applied when they come on and reversed when they
 * go off. The Dim tile can still override until the next lights change.
 */
object NightMode {
    private const val TAG = "CarPiNight"
    private val worker = Executors.newSingleThreadExecutor()

    /** Lights changed (from the script). */
    fun onLights(context: Context, on: Boolean) {
        val ctx = context.applicationContext
        val prefs = Prefs(ctx)
        prefs.lightsOn = on
        Log.i(TAG, "lights ${if (on) "ON" else "OFF"}")
        if (prefs.nightDim) Dimmer.setOn(ctx, on)
        if (prefs.nightDark) setDarkTheme(on)
    }

    /** An option was switched in the app: apply or undo it now if the lights are on. */
    fun onOptionChanged(context: Context, dim: Boolean? = null, dark: Boolean? = null) {
        val ctx = context.applicationContext
        if (Prefs(ctx).lightsOn != true) return
        dim?.let { Dimmer.setOn(ctx, it) }
        dark?.let { setDarkTheme(it) }
    }

    private fun setDarkTheme(on: Boolean) = worker.execute {
        val r = Root.run("cmd uimode night ${if (on) "yes" else "no"}")
        if (!r.ok) Log.w(TAG, "dark theme: ${r.err}")
    }
}
