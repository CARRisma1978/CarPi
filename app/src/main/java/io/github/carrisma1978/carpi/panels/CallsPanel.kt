package io.github.carrisma1978.carpi.panels

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.R
import io.github.carrisma1978.carpi.calls.CallCard
import io.github.carrisma1978.carpi.calls.CallLink

/** Calls: link to CarPi Link on the phone, the current call, call card on/off and a test card. */
class CallsPanel(activity: Activity) : Panel(activity) {
    private val prefs = Prefs(activity)
    private lateinit var linkText: TextView
    private lateinit var callText: TextView
    private val refresh: () -> Unit = { update() }

    override fun createView(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL

        addView(text("Phone", 18f, bold = true))
        linkText = text("", 16f).apply { setPadding(0, dp(2), 0, dp(2)) }
        addView(linkText)
        callText = text("", 16f, dim = true).apply { setPadding(0, 0, 0, dp(8)) }
        addView(callText)

        addView(Switch(activity).apply {
            text = "Show the call card"
            textSize = 18f
            setTextColor(activity.getColor(R.color.text))
            isChecked = prefs.callCardOn
            setPadding(0, dp(10), 0, dp(4))
            setOnCheckedChangeListener { _, on -> prefs.callCardOn = on }
        })
        addView(text("Caller's name and number with Accept and Decline, over any app. " +
            "Music pauses during a call. Steering-wheel buttons can also answer and end calls.", 14f, dim = true))

        // Width: slider in 5 % steps, test card shown on release (as the Media player popup)
        val min = CallCard.MIN_WIDTH
        val steps = (CallCard.MAX_WIDTH - min) / 5
        fun pct(i: Int) = min + i * 5
        val widthText = text("", 22f, bold = true).apply { gravity = Gravity.CENTER }
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, dp(4))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(text("Card width", 18f))
                addView(text("Of the screen", 13f, dim = true))
            }, LinearLayout.LayoutParams(dp(130), LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(SeekBar(activity).apply {
                max = steps
                progress = (prefs.callCardWidth.coerceIn(min, CallCard.MAX_WIDTH) - min) / 5
                widthText.text = "${pct(progress)} %"
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                        widthText.text = "${pct(p)} %"
                        prefs.callCardWidth = pct(p)
                    }
                    override fun onStartTrackingTouch(sb: SeekBar) {}
                    override fun onStopTrackingTouch(sb: SeekBar) = CallCard.showTest(activity)
                })
            }, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(widthText, LinearLayout.LayoutParams(dp(90), LinearLayout.LayoutParams.WRAP_CONTENT))
        })

        addView(Button(activity).apply {
            text = "Show test card"
            isAllCaps = false
            textSize = 16f
            setOnClickListener { CallCard.showTest(activity) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })

        addView(text("Setting up", 18f, bold = true).apply { setPadding(0, dp(22), 0, dp(2)) })
        addView(text("Install CarPi Link on the phone, allow its permissions, then tap " +
            "\"Pair with the car\" there and choose this CarPi. The phone connects by itself " +
            "whenever it is in range.", 14f, dim = true))
    }

    override fun onShown() { CallLink.addListener(refresh); update() }
    override fun onHidden() { CallLink.removeListener(refresh) }

    private fun update() {
        linkText.text = CallLink.status
        linkText.setTextColor(activity.getColor(if (CallLink.connected) R.color.text else R.color.text_dim))
        callText.text = when (CallLink.state) {
            CallLink.State.IDLE -> "No call"
            CallLink.State.RINGING -> "Ringing: ${who()}"
            CallLink.State.DIALING -> "Calling ${who()}"
            CallLink.State.ACTIVE -> "In call with ${who()}"
        }
    }

    private fun who() = CallLink.name.ifEmpty { CallLink.number.ifEmpty { "unknown" } }
}
