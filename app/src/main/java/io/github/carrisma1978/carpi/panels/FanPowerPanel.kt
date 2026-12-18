package io.github.carrisma1978.carpi.panels

import android.app.Activity
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import io.github.carrisma1978.carpi.R
import io.github.carrisma1978.carpi.power.CarConf
import io.github.carrisma1978.carpi.power.ScriptInstaller
import android.app.AlertDialog
import kotlin.concurrent.thread

/**
 * Fan & power: live CPU temperature / fan / ignition, and the settings in carpi.conf
 * that the CarPiHAT script reads (changes apply within a few seconds, no restart).
 * The script ships in the app and can be installed, updated or started from here.
 */
class FanPowerPanel(activity: Activity) : Panel(activity) {
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var shown = false
    @Volatile private var polling = false
    @Volatile private var busy = false

    private enum class ScriptState(val label: String, val good: Boolean) {
        RUNNING("Running", true), STOPPED("Stopped", false),
        UPDATE("Update ready", false), MISSING("Not installed", false),
    }
    private var scriptState: ScriptState? = null
    private val bundledMd5 by lazy { ScriptInstaller.bundledMd5(activity) }

    private lateinit var scriptText: TextView
    private lateinit var scriptRow: LinearLayout
    private lateinit var scriptInfo: TextView
    private lateinit var scriptButton: Button
    private lateinit var tempText: TextView
    private lateinit var fanText: TextView
    private lateinit var ampText: TextView
    private lateinit var ignText: TextView
    private lateinit var message: TextView
    private lateinit var saveButton: Button

    private var saved: Map<String, Int> = CarConf.defaults()
    private val values = CarConf.defaults().toMutableMap()
    private val valueViews = mutableMapOf<String, TextView>()
    private var loaded = false
    private lateinit var modeGroup: RadioGroup
    private lateinit var modeHint: TextView
    private val rowViews = mutableMapOf<String, View>()
    private var settingMode = false
    private var lastStatus: CarConf.Status? = null

    override fun createView(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL

        // Live status
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            scriptText = statusCell(this, "Script")
            tempText = statusCell(this, "CPU")
            fanText = statusCell(this, "Fan")
            ignText = statusCell(this, "Ignition")
            ampText = statusCell(this, "Amp")
        })

        // Script install / update / start (hidden while the current script is running)
        scriptRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, 0)
            visibility = View.GONE
            scriptInfo = text("", 16f)
            addView(scriptInfo, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            scriptButton = button("") { confirmScriptAction() }
            addView(scriptButton)
        }
        addView(scriptRow)

        // Fan mode: Off / On / Auto, saved straight away. Plus Test fan.
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, 0)
            addView(text("Fan", 18f, bold = true), LinearLayout.LayoutParams(dp(70), WRAP_CONTENT))
            modeGroup = RadioGroup(activity).apply {
                orientation = RadioGroup.HORIZONTAL
                listOf(CarConf.MODE_OFF to "Off", CarConf.MODE_ON to "On", CarConf.MODE_AUTO to "Auto").forEach { (m, label) ->
                    addView(RadioButton(activity).apply {
                        id = MODE_ID_BASE + m
                        text = label
                        textSize = 18f
                        setTextColor(activity.getColor(R.color.text))
                        buttonTintList = android.content.res.ColorStateList.valueOf(activity.getColor(R.color.menu_selected))
                        setPadding(dp(4), 0, dp(24), 0)
                    })
                }
                setOnCheckedChangeListener { _, id -> if (!settingMode) setMode(id - MODE_ID_BASE) }
            }
            addView(modeGroup, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(button("Test fan") { testFan() })
        })
        modeHint = text("", 13f, dim = true)
        addView(modeHint)

        addView(text("Settings", 18f, bold = true).apply { setPadding(0, dp(20), 0, dp(4)) })
        for (s in CarConf.SETTINGS) if (s.key != "FAN_MODE") addView(settingRow(s).also { rowViews[s.key] = it })

        message = text("", 16f).apply { setPadding(0, dp(12), 0, 0) }
        addView(message)

        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(16))
            saveButton = button("Save") { save() }
            addView(saveButton)
            // The fan mode is saved as soon as it is picked, so these leave it alone.
            addView(button("Undo changes") { values.putAll(saved); refreshValues() })
            addView(button("Defaults") {
                values.putAll(CarConf.defaults() - "FAN_MODE"); refreshValues()
            })
        })
    }

    private fun statusCell(row: LinearLayout, label: String): TextView {
        val cell = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(label, 14f, dim = true))
        }
        val value = text("…", 22f, bold = true)
        cell.addView(value)
        row.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        return value
    }

    private fun settingRow(s: CarConf.Setting): View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(6), 0, dp(6))

        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(s.label, 18f))
            addView(text(s.hint, 13f, dim = true))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))

        addView(button("−") { change(s, -s.step) }, LinearLayout.LayoutParams(dp(64), dp(52)))
        val v = text("", 22f, bold = true).apply { gravity = Gravity.CENTER }
        valueViews[s.key] = v
        addView(v, LinearLayout.LayoutParams(dp(110), WRAP_CONTENT))
        addView(button("+") { change(s, s.step) }, LinearLayout.LayoutParams(dp(64), dp(52)))
    }

    private fun button(label: String, onClick: () -> Unit) = Button(activity).apply {
        text = label
        isAllCaps = false
        textSize = 18f
        setOnClickListener { onClick() }
    }

    private fun change(s: CarConf.Setting, delta: Int) {
        values[s.key] = (values.getValue(s.key) + delta).coerceIn(s.min, s.max)
        refreshValues()
    }

    /** Off / On / Auto: saved at once (only FAN_MODE changes; other edits stay unsaved). */
    private fun setMode(mode: Int) {
        if (!loaded) { showMode(); return }   // settings not read yet: don't overwrite the file
        val toSave = saved.toMutableMap().apply { put("FAN_MODE", mode) }
        values["FAN_MODE"] = mode
        showMode()
        thread(isDaemon = true) {
            val err = CarConf.save(toSave)
            activity.runOnUiThread {
                if (!shown) return@runOnUiThread
                if (err == null) { saved = toSave; refreshValues() } else showMessage(err, bad = true)
            }
        }
    }

    /** Ticks the mode button and greys out the Auto-only rows in Off and On. */
    private fun showMode() {
        val mode = values.getValue("FAN_MODE")
        settingMode = true
        modeGroup.check(MODE_ID_BASE + mode)
        settingMode = false
        val auto = mode == CarConf.MODE_AUTO
        for (k in CarConf.AUTO_ONLY) rowViews[k]?.let { setEnabledAll(it, auto); it.alpha = if (auto) 1f else 0.4f }
        modeHint.text = when (mode) {
            CarConf.MODE_OFF -> "Fan always off, whatever the temperature. CarPi warns you if the CPU gets too hot."
            CarConf.MODE_ON -> "Fan always on while the Pi is running."
            else -> "Fan switched by CPU temperature, using the settings below."
        }
    }

    private fun setEnabledAll(v: View, on: Boolean) {
        v.isEnabled = on
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) setEnabledAll(v.getChildAt(i), on)
    }

    private fun testFan() {
        when {
            scriptState == ScriptState.UPDATE -> { toast("Update the script first (button above)"); return }
            scriptState != ScriptState.RUNNING -> { toast("The CarPiHAT script isn't running"); return }
            lastStatus?.fanOn == true -> { toast("Fan is already running"); return }
        }
        thread(isDaemon = true) {
            val err = CarConf.testFan()
            activity.runOnUiThread { toast(err ?: "Fan running for 10 seconds") }
        }
    }

    private fun toast(s: String) = android.widget.Toast.makeText(activity, s, android.widget.Toast.LENGTH_LONG).show()

    private fun refreshValues() {
        showMode()
        for (s in CarConf.SETTINGS) {
            if (s.key == "FAN_MODE") continue
            val v = values.getValue(s.key)
            valueViews[s.key]?.apply {
                text = "$v ${s.unit}"
                typeface = if (v != saved[s.key]) Typeface.defaultFromStyle(Typeface.BOLD_ITALIC) else Typeface.DEFAULT_BOLD
                setTextColor(activity.getColor(if (v != saved[s.key]) R.color.menu_selected else R.color.text))
            }
        }
        val dirty = values != saved
        saveButton.isEnabled = loaded && dirty
        val err = CarConf.validate(values)
        when {
            err != null -> showMessage(err, bad = true)
            dirty -> showMessage("Not saved yet", bad = false)
            else -> showMessage("", bad = false)
        }
    }

    private fun showMessage(s: String, bad: Boolean) {
        message.text = s
        message.setTextColor(activity.getColor(if (bad) R.color.bad else R.color.text_dim))
    }

    private fun load() {
        showMessage("Reading settings…", bad = false)
        saveButton.isEnabled = false
        thread(isDaemon = true) {
            val l = CarConf.load()
            activity.runOnUiThread {
                if (!shown) return@runOnUiThread
                saved = l.values
                values.clear(); values.putAll(l.values)
                loaded = true
                refreshValues()
                if (!l.exists) showMessage("No settings file yet: showing defaults. Save to create it.", bad = false)
            }
        }
    }

    private fun save() {
        val toSave = values.toMap()
        saveButton.isEnabled = false
        showMessage("Saving…", bad = false)
        thread(isDaemon = true) {
            val err = CarConf.save(toSave)
            activity.runOnUiThread {
                if (!shown) return@runOnUiThread
                if (err == null) {
                    saved = toSave
                    refreshValues()
                    showMessage(
                        if (scriptState == ScriptState.RUNNING) "Saved. The script applies it within a few seconds."
                        else "Saved. It applies once the script is running.", bad = false)
                } else {
                    refreshValues()
                    showMessage(err, bad = true)
                }
            }
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (!shown) return
            if (!polling) {
                polling = true
                thread(isDaemon = true) {
                    val st = CarConf.status()
                    activity.runOnUiThread { polling = false; if (shown) showStatus(st) }
                }
            }
            handler.postDelayed(this, 2000)
        }
    }

    private fun showStatus(st: CarConf.Status) {
        fun set(v: TextView, s: String, good: Boolean?) {
            v.text = s
            v.setTextColor(activity.getColor(when (good) { true -> R.color.ok; false -> R.color.bad; null -> R.color.text }))
        }
        val state = when {
            st.scriptMd5 == null -> ScriptState.MISSING
            st.scriptMd5 != bundledMd5 -> ScriptState.UPDATE
            !st.scriptRunning -> ScriptState.STOPPED
            else -> ScriptState.RUNNING
        }
        lastStatus = st
        set(scriptText, state.label, state.good)
        set(tempText, st.cpuTemp?.let { "$it °C" } ?: "?", null)
        set(fanText, when (st.fanOn) { true -> "ON"; false -> "OFF"; null -> "?" }, null)
        set(ampText, when (st.ampOn) { true -> "ON"; false -> "OFF"; null -> "?" }, null)
        set(ignText, when (st.ignitionOn) { true -> "ON"; false -> "OFF"; null -> "?" }, null)

        if (state != scriptState && !busy) {
            scriptState = state
            scriptRow.visibility = if (state == ScriptState.RUNNING) View.GONE else View.VISIBLE
            scriptInfo.text = when (state) {
                ScriptState.MISSING -> "The CarPiHAT script is not installed: no amp, fan or safe shutdown control."
                ScriptState.UPDATE -> "A newer CarPiHAT script is included in this app."
                ScriptState.STOPPED -> "The CarPiHAT script is installed but not running."
                ScriptState.RUNNING -> ""
            }
            scriptButton.text = when (state) {
                ScriptState.MISSING -> "Install script"
                ScriptState.UPDATE -> "Update script"
                else -> "Start script"
            }
            scriptButton.isEnabled = true
        }
    }

    private fun confirmScriptAction() {
        val state = scriptState ?: return
        val what = when (state) {
            ScriptState.MISSING -> "Install the CarPiHAT script and start it?"
            ScriptState.UPDATE -> "Replace the installed CarPiHAT script with the one in this app and restart it? " +
                    "The old one is kept as a backup."
            else -> "Start the CarPiHAT script?"
        }
        AlertDialog.Builder(activity)
            .setMessage("$what\n\nIt controls the amp, the fan, night mode and shutting down when the ignition goes off.")
            .setPositiveButton(scriptButton.text) { _, _ -> runScriptAction(state) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun runScriptAction(state: ScriptState) {
        busy = true
        scriptButton.isEnabled = false
        scriptInfo.text = "Working…"
        thread(isDaemon = true) {
            val err = if (state == ScriptState.STOPPED) ScriptInstaller.restart()
                      else ScriptInstaller.installAndStart(activity)
            activity.runOnUiThread {
                busy = false
                scriptState = null   // let the next status poll redraw the row
                if (shown) showMessage(err ?: "Done: the script is running.", bad = err != null)
            }
        }
    }

    private companion object { const val MODE_ID_BASE = 7100 }

    override fun onShown() {
        shown = true
        scriptState = null
        load()
        handler.post(poll)
    }

    override fun onHidden() {
        shown = false
        handler.removeCallbacks(poll)
    }
}
