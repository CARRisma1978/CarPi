package io.github.carrisma1978.carpi.night

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receives "lights on/off" from the CarPiHAT script (am broadcast, as root). Only senders
 * holding WRITE_SECURE_SETTINGS (root, shell, system) may send it; see the manifest.
 */
class LightsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION || !intent.hasExtra("on")) return
        NightMode.onLights(context, intent.getBooleanExtra("on", false))
    }

    companion object {
        const val ACTION = "io.github.carrisma1978.carpi.action.LIGHTS"
    }
}
