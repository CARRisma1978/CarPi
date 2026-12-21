package io.github.carrisma1978.carpi.panels

import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.widget.SeekBar
import android.graphics.drawable.Icon
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.R
import io.github.carrisma1978.carpi.display.DimTileService
import io.github.carrisma1978.carpi.display.Dimmer
import io.github.carrisma1978.carpi.night.NightMode

/**
 * Display: screen dim on/off, the two brightness levels (USB backlight), and what
 * happens when the headlights come on (dim, dark theme).
 */
class DisplayPanel(activity: Activity) : Panel(activity) {
    private val prefs = Prefs(activity)
    private lateinit var dimSwitch: Switch
    private lateinit var lightsText: TextView
    private lateinit var dimBar: LevelBar
    private lateinit var normalBar: LevelBar
    private lateinit var message: TextView

    override fun createView(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL

        dimSwitch = Switch(activity).apply {
            text = "Dim the Screen"
            textSize = 22f
            setTextColor(activity.getColor(R.color.text))
            isChecked = prefs.dimOn
            setPadding(0, dp(8), 0, dp(8))
            setOnCheckedChangeListener { _, on -> Dimmer.setOn(activity, on, ::done) }
        }
        addView(dimSwitch)
        addView(text("Also on the \"Dim\" tile when you pull down from the top of the screen.", 14f, dim = true))

        addView(text("Brightness", 18f, bold = true).apply { setPadding(0, dp(24), 0, dp(4)) })
        addView(text("The screen has ten brightness levels: 1 is the darkest, 10 the brightest. " +
            "Android's brightness slider changes the level in use, and moves when Dim is switched.", 14f, dim = true))
        // Level 1-10 = the backlight's 10, 20 ... 100 % (the only values the screen accepts).
        dimBar = levelSlider(this, "When Dimmed", "Brightness with Dim on") {
            prefs.dimLevel = Dimmer.fromStep(it); if (prefs.dimOn) Dimmer.apply(activity, ::done)
        }
        normalBar = levelSlider(this, "Normal", "Brightness with Dim off") {
            prefs.normalLevel = Dimmer.fromStep(it); if (!prefs.dimOn) Dimmer.apply(activity, ::done)
        }

        message = text("", 16f).apply { setPadding(0, dp(12), 0, 0) }
        addView(message)

        if (Build.VERSION.SDK_INT >= 33) {
            addView(Button(activity).apply {
                text = "Add Dim Tile to Quick Settings"
                isAllCaps = false
                textSize = 18f
                setOnClickListener { addTile() }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(16) })
        }

        // Headlights (ILLUM)
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(28), 0, dp(4))
            addView(text("Headlights", 18f, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            lightsText = text("", 18f, bold = true)
            addView(lightsText)
        })
        addView(text("When the headlights have been on for 3 s; undone when they go off. " +
                "The Dim tile still works in between.", 14f, dim = true))
        addView(optionSwitch("Dim the Screen", prefs.nightDim) {
            prefs.nightDim = it; NightMode.onOptionChanged(activity, dim = it)
        })
        addView(optionSwitch("Dark Theme", prefs.nightDark) {
            prefs.nightDark = it; NightMode.onOptionChanged(activity, dark = it)
        })
    }

    private fun optionSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) = Switch(activity).apply {
        text = label
        textSize = 18f
        setTextColor(activity.getColor(R.color.text))
        isChecked = checked
        setPadding(0, dp(6), 0, dp(6))
        setOnCheckedChangeListener { _, on -> onChange(on) }
    }

    /** A level slider row: label, a notched SeekBar (Level 1-10) and "Level N". */
    private class LevelBar(val bar: SeekBar, val value: TextView) {
        fun show(step: Int) { bar.progress = step - 1; value.text = "Level $step" }
    }

    /** "label  [——|——|——]  Level 6" row. onChange gets the level (1-10) when the user moves it. */
    private fun levelSlider(parent: LinearLayout, label: String, hint: String, onChange: (Int) -> Unit): LevelBar {
        val value = text("", 20f, bold = true).apply { gravity = Gravity.CENTER }
        val accent = activity.getColor(R.color.menu_selected)
        val tick = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(activity.getColor(R.color.text_dim))
            setSize(dp(6), dp(6))
        }
        val bar = SeekBar(activity).apply {
            max = 9                      // Level 1-10
            tickMark = tick
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    value.text = "Level ${p + 1}"
                    if (fromUser) onChange(p + 1)
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }
        parent.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(label, 18f))
                addView(text(hint, 13f, dim = true))
            }, LinearLayout.LayoutParams(dp(220), WRAP_CONTENT))
            addView(bar, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(value, LinearLayout.LayoutParams(dp(110), WRAP_CONTENT))
        })
        return LevelBar(bar, value)
    }

    /** Called on the worker thread after the backlight was set. */
    private fun done(err: String?) = activity.runOnUiThread {
        message.text = err ?: ""
        message.setTextColor(activity.getColor(R.color.bad))
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT < 33) return
        val sbm = activity.getSystemService(StatusBarManager::class.java)
        sbm.requestAddTileService(
            ComponentName(activity, DimTileService::class.java), "Dim",
            Icon.createWithResource(activity, R.drawable.ic_dim), activity.mainExecutor
        ) { result ->
            message.setTextColor(activity.getColor(R.color.text_dim))
            message.text = when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Dim tile added."
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "The Dim tile is already there."
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "Tile not added."
                else -> "Could not add the tile here: pull down Quick Settings, tap the pencil and drag Dim in."
            }
        }
    }

    // The tile and the brightness slider change these settings too: keep the panel in step.
    private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        activity.runOnUiThread { syncFromPrefs() }
    }

    private fun syncFromPrefs() {
        if (dimSwitch.isChecked != prefs.dimOn) {
            dimSwitch.setOnCheckedChangeListener(null)
            dimSwitch.isChecked = prefs.dimOn
            dimSwitch.setOnCheckedChangeListener { _, on -> Dimmer.setOn(activity, on, ::done) }
        }
        dimBar.show(Dimmer.step(prefs.dimLevel))
        normalBar.show(Dimmer.step(prefs.normalLevel))
        val lights = prefs.lightsOn
        lightsText.text = when (lights) { true -> "ON"; false -> "OFF"; null -> "not reported yet" }
        lightsText.setTextColor(activity.getColor(if (lights == null) R.color.text_dim else R.color.text))
    }

    override fun onShown() {
        syncFromPrefs()
        prefs.listen(prefsListener)
    }

    override fun onHidden() {
        prefs.unlisten(prefsListener)
    }
}
