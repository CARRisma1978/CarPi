package io.github.carrisma1978.carpi

import android.content.Context
import android.content.SharedPreferences

/**
 * App settings, kept in one SharedPreferences file ("carpi").
 * Each feature adds its own typed properties here as it is built.
 */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("carpi", Context.MODE_PRIVATE)

    /** Section shown in the side menu when the app was last closed. */
    var lastSection: String
        get() = sp.getString(KEY_LAST_SECTION, Section.ABOUT.id) ?: Section.ABOUT.id
        set(value) = sp.edit().putString(KEY_LAST_SECTION, value).apply()

    /** Side-menu order (section ids). Unknown ids are dropped and new sections appended. */
    var menuOrder: List<Section>
        get() {
            val saved = (sp.getString(KEY_MENU_ORDER, null) ?: "").split(',').mapNotNull { id ->
                Section.values().firstOrNull { it.id == id }
            }.distinct()
            return saved + Section.values().filter { it !in saved }
        }
        set(value) = sp.edit().putString(KEY_MENU_ORDER, value.joinToString(",") { it.id }).apply()

    // Screen dimming (Waveshare USB backlight, percent)
    var dimOn: Boolean
        get() = sp.getBoolean("dim_on", false)
        set(value) = sp.edit().putBoolean("dim_on", value).apply()
    var dimLevel: Int
        get() = sp.getInt("dim_level", 30)
        set(value) = sp.edit().putInt("dim_level", value).apply()
    var normalLevel: Int
        get() = sp.getInt("normal_level", 100)
        set(value) = sp.edit().putInt("normal_level", value).apply()

    // Headlights (ILLUM, reported by the CarPiHAT script)
    /** Last reported state: true = lights on, false = off, null = not reported yet. */
    var lightsOn: Boolean?
        get() = if (sp.contains("lights_on")) sp.getBoolean("lights_on", false) else null
        set(value) = sp.edit().apply { if (value == null) remove("lights_on") else putBoolean("lights_on", value) }.apply()
    var nightDim: Boolean
        get() = sp.getBoolean("night_dim", true)
        set(value) = sp.edit().putBoolean("night_dim", value).apply()
    var nightDark: Boolean
        get() = sp.getBoolean("night_dark", true)
        set(value) = sp.edit().putBoolean("night_dark", value).apply()

    // HW monitor (widget + overlay)
    /** Seconds between updates, 2–5. */
    var hwInterval: Int
        get() = sp.getInt("hw_interval", 3)
        set(value) = sp.edit().putInt("hw_interval", value).apply()
    /** Background opacity in percent, 0–100. */
    var hwOpacity: Int
        get() = sp.getInt("hw_opacity", 60)
        set(value) = sp.edit().putInt("hw_opacity", value).apply()
    var overlayOn: Boolean
        get() = sp.getBoolean("overlay_on", false)
        set(value) = sp.edit().putBoolean("overlay_on", value).apply()
    /** Overlay position in pixels from the top left; -1 = not moved yet (top right). */
    var overlayX: Int
        get() = sp.getInt("overlay_x", -1)
        set(value) = sp.edit().putInt("overlay_x", value).apply()
    var overlayY: Int
        get() = sp.getInt("overlay_y", -1)
        set(value) = sp.edit().putInt("overlay_y", value).apply()
    /** Bar colour (ARGB) for the panel preview, widget and overlay. */
    var hwBarColor: Int
        get() = sp.getInt("hw_bar_color", 0xFFC2185B.toInt())
        set(value) = sp.edit().putInt("hw_bar_color", value).apply()

    // Volume widget
    var volOpacity: Int
        get() = sp.getInt("vol_opacity", hwOpacity)
        set(value) = sp.edit().putInt("vol_opacity", value).apply()
    var volBarColor: Int
        get() = sp.getInt("vol_bar_color", hwBarColor)
        set(value) = sp.edit().putInt("vol_bar_color", value).apply()
    /** Where the volume slider opens: 0 near the top, 1 centre, 2 near the bottom. */
    var volSliderPosition: Int
        get() = sp.getInt("vol_slider_position", 1)
        set(value) = sp.edit().putInt("vol_slider_position", value).apply()
    /** How long the volume slider stays after the last touch, in seconds. */
    var volSliderSeconds: Int
        get() = sp.getInt("vol_slider_seconds", 3)
        set(value) = sp.edit().putInt("vol_slider_seconds", value).apply()
    /** First time: takes the HW monitor's look, so later changes there don't alter this one. */
    fun initVolumeLook() {
        if (!sp.contains("vol_opacity")) volOpacity = hwOpacity
        if (!sp.contains("vol_bar_color")) volBarColor = hwBarColor
    }

    // Start-up sound
    /** content:// URI of the chosen sound; "" = none chosen yet. */
    var startupUri: String
        get() = sp.getString("startup_uri", "") ?: ""
        set(value) = sp.edit().putString("startup_uri", value).apply()
    var startupName: String
        get() = sp.getString("startup_name", "") ?: ""
        set(value) = sp.edit().putString("startup_name", value).apply()
    /** Percent of the media volume's maximum, used just for the start-up sound (shown as 1–25 = this / 4). */
    var startupVolume: Int
        get() = sp.getInt("startup_volume", 40)
        set(value) = sp.edit().putInt("startup_volume", value).apply()
    /** Seconds to wait after the amp comes on, so it is ready to play. */
    var startupDelay: Int
        get() = sp.getInt("startup_delay", 2)
        set(value) = sp.edit().putInt("startup_delay", value).apply()
    /**
     * What plays at start-up, in order: "off", "sound", "message", "sound_message", "message_sound".
     * Before the spoken message existed there was only the on/off switch (startup_on).
     */
    var startupMode: String
        get() = sp.getString("startup_mode", null) ?: if (sp.getBoolean("startup_on", false)) "sound" else "off"
        set(value) = sp.edit().putString("startup_mode", value).remove("startup_on").apply()
    /** The words spoken at start-up. */
    var startupMessage: String
        get() = sp.getString("startup_message", "Systems online. Welcome Adam") ?: ""
        set(value) = sp.edit().putString("startup_message", value).apply()
    /** Start the message with "Good morning / afternoon / evening". */
    var startupGreeting: Boolean
        get() = sp.getBoolean("startup_greeting", false)
        set(value) = sp.edit().putBoolean("startup_greeting", value).apply()
    /** Text-to-speech voice name; "" = Android's default voice. */
    var startupVoice: String
        get() = sp.getString("startup_voice", "") ?: ""
        set(value) = sp.edit().putString("startup_voice", value).apply()

    // Fan icon in the status bar (a silent notification while the fan runs)
    var fanIconOn: Boolean
        get() = sp.getBoolean("fan_icon_on", true)
        set(value) = sp.edit().putBoolean("fan_icon_on", value).apply()

    // Calls (CarPi Link)
    var callCardOn: Boolean
        get() = sp.getBoolean("call_card_on", true)
        set(value) = sp.edit().putBoolean("call_card_on", value).apply()
    /** Call card width in percent of the screen width, 35–95 in steps of 5 (45 ≈ the old fixed 440 dp). */
    var callCardWidth: Int
        get() = sp.getInt("call_card_width", 45)
        set(value) = sp.edit().putInt("call_card_width", value).apply()

    // Media player track popup
    var popupOn: Boolean
        get() = sp.getBoolean("popup_on", true)
        set(value) = sp.edit().putBoolean("popup_on", value).apply()
    /** Package of the chosen player; "" = any player. */
    var popupPlayer: String
        get() = sp.getString("popup_player", "") ?: ""
        set(value) = sp.edit().putString("popup_player", value).apply()
    /** 0 near the top, 1 centre, 2 near the bottom (always centred left-right). */
    var popupPosition: Int
        get() = sp.getInt("popup_position", 0)
        set(value) = sp.edit().putInt("popup_position", value).apply()
    var popupSeconds: Int
        get() = sp.getInt("popup_seconds", 4)
        set(value) = sp.edit().putInt("popup_seconds", value).apply()
    /** Popup width in percent of the screen width, 35–95 in steps of 5. */
    var popupWidth: Int
        get() = sp.getInt("popup_width", 35)
        set(value) = sp.edit().putInt("popup_width", value).apply()
    var popupArt: Boolean
        get() = sp.getBoolean("popup_art", true)
        set(value) = sp.edit().putBoolean("popup_art", value).apply()
    /** Players seen with a media session (package names), for the player list. */
    var seenPlayers: Set<String>
        get() = sp.getStringSet("seen_players", emptySet()) ?: emptySet()
        set(value) = sp.edit().putStringSet("seen_players", value).apply()

    fun listen(l: SharedPreferences.OnSharedPreferenceChangeListener) = sp.registerOnSharedPreferenceChangeListener(l)
    fun unlisten(l: SharedPreferences.OnSharedPreferenceChangeListener) = sp.unregisterOnSharedPreferenceChangeListener(l)

    /** Every stored setting, for Export settings. */
    fun all(): Map<String, *> = sp.all
    /** Raw editor, for Import settings. */
    fun edit(): SharedPreferences.Editor = sp.edit()

    // Generic string helpers (steering-wheel settings, stored as JSON).
    fun getString(key: String, default: String?) = sp.getString(key, default)
    fun putString(key: String, value: String?) = sp.edit().putString(key, value).apply()

    private companion object {
        const val KEY_LAST_SECTION = "last_section"
        const val KEY_MENU_ORDER = "menu_order"
    }
}
