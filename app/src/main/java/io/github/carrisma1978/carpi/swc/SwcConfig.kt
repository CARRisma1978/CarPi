package io.github.carrisma1978.carpi.swc

import io.github.carrisma1978.carpi.Prefs
import org.json.JSONArray
import org.json.JSONObject

/** What a press can do. LAUNCH uses SwcButton.shortApp / longApp. REPEAT (long press only) repeats the short action while held. */
enum class SwcAction(val label: String) {
    NONE("Nothing"),
    VOL_UP("Volume Up"),
    VOL_DOWN("Volume Down"),
    MUTE("Mute On/Off"),
    PLAY_PAUSE("Play / Pause"),
    NEXT("Next Track"),
    PREVIOUS("Previous Track"),
    LAUNCH("Open an App…"),
    NAV("Open Navigation App"),
    SWITCH("Switch Between Apps"),
    VOICE("Voice Assistant"),
    HOME("Home"),
    BACK("Back"),
    DIM("Screen Dim On/Off"),
    CALL_ANSWER("Answer Call"),
    CALL_DECLINE("Decline / End Call"),
    CALL_ANSWER_END("Answer / End Call"),
    REPEAT("Repeat Short Press While Held");

    companion object {
        fun of(name: String?) = values().firstOrNull { it.name == name } ?: NONE
    }
}

/** One learned steering-wheel button. volts < 0 = not learned yet. */
data class SwcButton(
    val name: String,
    val volts: Float = -1f,
    val short: SwcAction = SwcAction.NONE,
    val long: SwcAction = SwcAction.NONE,
    val shortApp: String = "",
    val longApp: String = "",
) {
    val learned get() = volts >= 0f
}

/** The buttons and the no-button level, stored as JSON in Prefs. */
object SwcConfig {
    private const val KEY = "swc_buttons"
    private const val KEY_IDLE = "swc_idle_volts"

    /** Readings within this many volts of a learned level count as that button. */
    const val TOLERANCE = 0.15f

    val DEFAULTS = listOf(
        SwcButton("Mode", short = SwcAction.PLAY_PAUSE, long = SwcAction.HOME),
        SwcButton("Up", short = SwcAction.NEXT),
        SwcButton("Down", short = SwcAction.PREVIOUS),
        SwcButton("Vol +", short = SwcAction.VOL_UP, long = SwcAction.REPEAT),
        SwcButton("Vol −", short = SwcAction.VOL_DOWN, long = SwcAction.REPEAT),
    )

    fun load(prefs: Prefs): List<SwcButton> {
        val s = prefs.getString(KEY, null) ?: return DEFAULTS
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                SwcButton(
                    o.getString("name"), o.optDouble("volts", -1.0).toFloat(),
                    SwcAction.of(o.optString("short")), SwcAction.of(o.optString("long")),
                    o.optString("shortApp"), o.optString("longApp"),
                )
            }
        } catch (_: Exception) { DEFAULTS }
    }

    fun save(prefs: Prefs, buttons: List<SwcButton>) {
        val a = JSONArray()
        buttons.forEach { b ->
            a.put(JSONObject().apply {
                put("name", b.name); put("volts", b.volts.toDouble())
                put("short", b.short.name); put("long", b.long.name)
                put("shortApp", b.shortApp); put("longApp", b.longApp)
            })
        }
        prefs.putString(KEY, a.toString())
    }

    /** Package of the navigation app for NAV; "" = Google Maps if installed. */
    fun navApp(prefs: Prefs) = prefs.getString("swc_nav_app", "") ?: ""
    fun setNavApp(prefs: Prefs, pkg: String) = prefs.putString("swc_nav_app", pkg)
    const val GOOGLE_MAPS = "com.google.android.apps.maps"

    /** The two apps SWITCH goes between (n = 1 or 2); "" = not chosen. */
    fun switchApp(prefs: Prefs, n: Int) = prefs.getString("swc_switch_app$n", "") ?: ""
    fun setSwitchApp(prefs: Prefs, n: Int, pkg: String) = prefs.putString("swc_switch_app$n", pkg)

    /** Level with no button pressed (3.30 V on the bench, about 2.70 V in the Honda). < 0 = not learned. */
    fun idleVolts(prefs: Prefs) = prefs.getString(KEY_IDLE, null)?.toFloatOrNull() ?: -1f
    fun setIdleVolts(prefs: Prefs, v: Float) = prefs.putString(KEY_IDLE, v.toString())
}
