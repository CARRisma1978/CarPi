package io.github.carrisma1978.carpi.panels

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.R
import io.github.carrisma1978.carpi.monitor.FanIcon
import io.github.carrisma1978.carpi.monitor.HwMonitor
import io.github.carrisma1978.carpi.monitor.HwOverlay
import io.github.carrisma1978.carpi.monitor.HwSnapshot
import io.github.carrisma1978.carpi.monitor.HwView
import io.github.carrisma1978.carpi.monitor.HwWidget

/** HW monitor: live preview (same look as the widget), widget and overlay settings. */
class HwMonitorPanel(activity: Activity) : Panel(activity) {
    private val prefs = Prefs(activity)
    private lateinit var preview: View
    private lateinit var sinceBoot: TextView
    private lateinit var message: TextView
    private lateinit var overlaySwitch: Switch

    private val onReading: (HwSnapshot) -> Unit = { s ->
        HwView.bind(preview, s, prefs)
        val ever = HwSnapshot.throttleText(s.throttleEver)
        sinceBoot.text = if (ever.isEmpty()) "No under-voltage or throttling since start-up."
                         else "Since start-up: $ever"
        sinceBoot.setTextColor(activity.getColor(if (ever.isEmpty()) R.color.ok else R.color.bad))
    }

    override fun createView(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL

        // Left: live preview
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            preview = LayoutInflater.from(activity).inflate(R.layout.hw_monitor, this, false)
            HwView.bind(preview, HwMonitor.last, prefs)
            addView(preview, LinearLayout.LayoutParams(dp(240), WRAP_CONTENT))
            sinceBoot = text("Reading…", 14f, dim = true).apply { setPadding(0, dp(8), 0, 0) }
            addView(sinceBoot)
        }, LinearLayout.LayoutParams(dp(250), WRAP_CONTENT))

        // Right: settings
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), 0, 0, 0)

            stepRow(this, "Update Every", "While the screen is on", "s", 2, 5, 1, prefs.hwInterval) {
                prefs.hwInterval = it; HwMonitor.refreshNow()
            }
            stepRow(this, "Background", "0 % = clear, 100 % = solid black", "%", 0, 100, 10, prefs.hwOpacity) {
                prefs.hwOpacity = it; HwMonitor.refreshNow()
            }

            // Label on its own line: all nine swatches did not fit beside it.
            addView(text("Bar Colour", 18f).apply { setPadding(0, dp(6), 0, 0) })
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
                BAR_COLOURS.forEach { c ->
                    val sw = View(activity)
                    swatches += sw to c
                    sw.setOnClickListener {
                        prefs.hwBarColor = c
                        HwView.bind(preview, HwMonitor.last, prefs)
                        markSwatches()
                        HwMonitor.refreshNow()
                    }
                    addView(sw, LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(8) })
                }
            })
            markSwatches()

            addView(Button(activity).apply {
                text = "Add Widget to Home Screen"
                isAllCaps = false
                textSize = 18f
                setOnClickListener { addWidget() }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(12) })

            addView(text("On Top of Other Apps", 18f, bold = true).apply { setPadding(0, dp(24), 0, dp(4)) })
            overlaySwitch = Switch(activity).apply {
                text = "Show Over Every App"
                textSize = 18f
                setTextColor(activity.getColor(R.color.text))
                isChecked = prefs.overlayOn
                setPadding(0, dp(6), 0, dp(6))
                setOnCheckedChangeListener { _, on -> setOverlay(on) }
            }
            addView(overlaySwitch)
            addView(text("To move it, long-press the box and drag it.", 14f, dim = true))

            addView(text("Status Bar", 18f, bold = true).apply { setPadding(0, dp(24), 0, dp(4)) })
            addView(Switch(activity).apply {
                text = "Fan Icon in Status Bar"
                textSize = 18f
                setTextColor(activity.getColor(R.color.text))
                isChecked = prefs.fanIconOn
                setPadding(0, dp(6), 0, dp(6))
                setOnCheckedChangeListener { _, on -> prefs.fanIconOn = on; FanIcon.refresh(activity) }
            })
            addView(text("Shows a fan symbol at the top of the screen while the fan runs.", 14f, dim = true))

            message = text("", 16f).apply { setPadding(0, dp(12), 0, 0) }
            addView(message)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }

    private fun stepRow(parent: LinearLayout, label: String, hint: String, unit: String,
                        min: Int, max: Int, step: Int, start: Int, onChange: (Int) -> Unit) {
        var current = start.coerceIn(min, max)
        val value = text("$current $unit", 22f, bold = true).apply { gravity = Gravity.CENTER }
        fun change(d: Int) {
            val n = (current + d).coerceIn(min, max)
            if (n != current) { current = n; value.text = "$n $unit"; onChange(n) }
        }
        parent.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(label, 18f))
                addView(text(hint, 13f, dim = true))
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(Button(activity).apply { text = "−"; textSize = 18f; setOnClickListener { change(-step) } },
                LinearLayout.LayoutParams(dp(64), dp(52)))
            addView(value, LinearLayout.LayoutParams(dp(90), WRAP_CONTENT))
            addView(Button(activity).apply { text = "+"; textSize = 18f; setOnClickListener { change(step) } },
                LinearLayout.LayoutParams(dp(64), dp(52)))
        })
    }

    private val swatches = mutableListOf<Pair<View, Int>>()

    /** Round colour swatches; the chosen one has a white ring. */
    private fun markSwatches() = swatches.forEach { (v, c) ->
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(c)
            if (c == prefs.hwBarColor) setStroke(dp(4), Color.WHITE)
        }
    }

    private fun setOverlay(on: Boolean) {
        prefs.overlayOn = on
        if (!on || HwOverlay.canShow(activity)) { HwOverlay.sync(activity); return }
        say("Allowing \"Display over other apps\"…", false)
        Thread {
            val ok = HwOverlay.grantPermission(activity)
            activity.runOnUiThread {
                if (ok && HwOverlay.canShow(activity)) {
                    say("", false)
                    HwOverlay.sync(activity)
                } else {
                    say("Could not allow \"Display over other apps\". Root needed.", true)
                    prefs.overlayOn = false
                    overlaySwitch.setOnCheckedChangeListener(null)
                    overlaySwitch.isChecked = false
                    overlaySwitch.setOnCheckedChangeListener { _, v -> setOverlay(v) }
                }
            }
        }.start()
    }

    private fun addWidget() {
        val awm = AppWidgetManager.getInstance(activity)
        if (awm.isRequestPinAppWidgetSupported) {
            awm.requestPinAppWidget(ComponentName(activity, HwWidget::class.java), null, null)
            say("Confirm on the screen, or long-press the home screen → Widgets → CarPi.", false)
        } else {
            say("Long-press the home screen → Widgets → CarPi, and drag the HW monitor out.", false)
        }
    }

    private fun say(s: String, bad: Boolean) {
        message.text = s
        message.setTextColor(activity.getColor(if (bad) R.color.bad else R.color.text_dim))
    }

    override fun onShown() = HwMonitor.addListener(onReading)
    override fun onHidden() = HwMonitor.removeListener(onReading)

    private companion object {
        /** Pink (default), red, orange, amber, green, teal, blue, purple, white. */
        val BAR_COLOURS = listOf(
            0xFFC2185B, 0xFFE53935, 0xFFFB8C00, 0xFFFFB300, 0xFF43A047,
            0xFF00897B, 0xFF1E88E5, 0xFF8E24AA, 0xFFE0E0E0,
        ).map { it.toInt() }
    }
}
