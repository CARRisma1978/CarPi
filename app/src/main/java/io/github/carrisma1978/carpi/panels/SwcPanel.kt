package io.github.carrisma1978.carpi.panels

import android.app.Activity
import android.app.AlertDialog
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.R
import io.github.carrisma1978.carpi.swc.SwcAction
import io.github.carrisma1978.carpi.swc.SwcActions
import io.github.carrisma1978.carpi.swc.SwcButton
import io.github.carrisma1978.carpi.swc.SwcConfig
import io.github.carrisma1978.carpi.swc.SwcEngine
import java.util.Locale
import kotlin.math.abs

/**
 * Steering wheel, layout A: live reading at the top, then one row per button with its
 * learned level, a Learn button and the short- and long-press actions.
 */
class SwcPanel(activity: Activity) : Panel(activity) {
    private val prefs = Prefs(activity)
    private var buttons = SwcConfig.load(prefs).toMutableList()

    private lateinit var liveVolts: TextView
    private lateinit var liveButton: TextView
    private lateinit var status: TextView
    private lateinit var allowButton: Button
    private lateinit var lastText: TextView
    private lateinit var message: TextView
    private lateinit var idleText: TextView
    private lateinit var rows: LinearLayout

    // Learning: index of the button (-1 = no-button level), samples so far.
    private var learning: Int? = null
    private val samples = mutableListOf<Float>()
    private var learnStarted = 0L

    private val onLive: (SwcEngine.Live) -> Unit = { live ->
        liveVolts.text = live.volts?.let { String.format(Locale.UK, "%.2f V", it) } ?: "-- V"
        liveButton.text = live.button ?: if (live.volts != null) "no button" else ""
        lastText.text = if (live.lastAction.isEmpty()) "" else "Last: ${live.lastAction}"
        showStatus(live.connected)
        live.volts?.let { learnStep(it) }
    }

    override fun createView(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL

        // Live box
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(activity.getColor(R.color.menu_bg))
            setPadding(dp(16), dp(10), dp(16), dp(10))
            liveVolts = text("-- V", 34f, bold = true)
            addView(liveVolts, LinearLayout.LayoutParams(dp(170), WRAP_CONTENT))
            liveButton = text("", 26f, bold = true)
            addView(liveButton, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                status = text("", 15f)
                addView(status)
                allowButton = Button(activity).apply {
                    text = "Allow USB"; isAllCaps = false; textSize = 15f
                    setOnClickListener { SwcEngine.requestPermission(activity) }
                }
                addView(allowButton)
            })
        })
        lastText = text("", 15f, dim = true).apply { setPadding(0, dp(4), 0, 0) }
        addView(lastText)
        message = text("", 17f).apply { setPadding(0, dp(6), 0, dp(4)) }
        addView(message)

        // Header
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(2))
            addView(text("Button", 14f, dim = true), LinearLayout.LayoutParams(dp(100), WRAP_CONTENT))
            addView(text("Level", 14f, dim = true), LinearLayout.LayoutParams(dp(70), WRAP_CONTENT))
            addView(View(activity), LinearLayout.LayoutParams(dp(100), 1))
            addView(text("Short Press", 14f, dim = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(text("Long Press (Hold)", 14f, dim = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        })
        rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        addView(rows)
        buildRows()

        // No-button level
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
            addView(text("No Button", 17f), LinearLayout.LayoutParams(dp(100), WRAP_CONTENT))
            idleText = text("", 17f)
            addView(idleText, LinearLayout.LayoutParams(dp(70), WRAP_CONTENT))
            addView(smallButton("Learn") { startLearn(-1) }, LinearLayout.LayoutParams(dp(92), dp(48)))
        })
        // Navigation app for "Open navigation app"
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
            addView(text("Navigation App", 17f), LinearLayout.LayoutParams(dp(170), WRAP_CONTENT))
            navButton = smallButton(navLabel()) { pickNavApp() }
            addView(navButton, LinearLayout.LayoutParams(dp(260), dp(48)))
            addView(text("  Used by \"Open Navigation App\"", 13f, dim = true))
        })

        // The two apps for "Switch Between Apps"
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
            addView(text("Switch Between", 17f), LinearLayout.LayoutParams(dp(170), WRAP_CONTENT))
            switchButtons = (1..2).map { n -> smallButton(switchLabel(n)) { pickSwitchApp(n) } }
            switchButtons.forEach {
                addView(it, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) })
            }
        })
        addView(text("Used by \"Switch Between Apps\": opens app 1, or app 2 if app 1 is on screen", 13f, dim = true))

        addView(text("Tap a button's name to rename it.", 13f, dim = true)
            .apply { setPadding(0, dp(8), 0, 0) })
        showIdle()
    }

    private fun buildRows() {
        rows.removeAllViews()
        buttons.forEachIndexed { i, b ->
            rows.addView(LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(3), 0, dp(3))
                addView(text(b.name, 18f, bold = true).apply {
                    setOnClickListener { rename(i) }
                }, LinearLayout.LayoutParams(dp(100), WRAP_CONTENT))
                addView(text(if (b.learned) String.format(Locale.UK, "%.2f", b.volts) else "—", 17f,
                    dim = !b.learned), LinearLayout.LayoutParams(dp(70), WRAP_CONTENT))
                addView(smallButton("Learn") { startLearn(i) }, LinearLayout.LayoutParams(dp(92), dp(48)))
                addView(View(activity), LinearLayout.LayoutParams(dp(8), 1))
                addView(smallButton(actionLabel(b.short, b.shortApp)) { pickAction(i, long = false) },
                    LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) })
                addView(smallButton(actionLabel(b.long, b.longApp)) { pickAction(i, long = true) },
                    LinearLayout.LayoutParams(0, dp(48), 1f))
            })
        }
    }

    private fun smallButton(label: String, onClick: () -> Unit) = Button(activity).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        setOnClickListener { onClick() }
    }

    private fun actionLabel(a: SwcAction, app: String) =
        if (a == SwcAction.LAUNCH) "Open ${appLabel(app)}" else a.label

    private fun appLabel(pkg: String): String = try {
        activity.packageManager.getApplicationLabel(activity.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { "app" }

    private fun pickAction(i: Int, long: Boolean) {
        val options = SwcAction.values().filter { long || it != SwcAction.REPEAT }
        AlertDialog.Builder(activity)
            .setTitle("${buttons[i].name}: ${if (long) "Long Press" else "Short Press"}")
            .setItems(options.map { it.label }.toTypedArray()) { _, which ->
                val a = options[which]
                if (a == SwcAction.LAUNCH) pickApp(i, long) else update(i) {
                    if (long) it.copy(long = a) else it.copy(short = a)
                }
                if (a == SwcAction.SWITCH) pickMissingSwitchApp()
            }.show()
    }

    private fun pickApp(i: Int, long: Boolean) {
        val apps = SwcActions.launcherApps(activity).filter { it.first != activity.packageName }
        AlertDialog.Builder(activity)
            .setTitle("Open Which App?")
            .setItems(apps.map { it.second }.toTypedArray()) { _, which ->
                val pkg = apps[which].first
                update(i) {
                    if (long) it.copy(long = SwcAction.LAUNCH, longApp = pkg)
                    else it.copy(short = SwcAction.LAUNCH, shortApp = pkg)
                }
            }.show()
    }

    private lateinit var navButton: Button

    private fun navLabel(): String {
        val pkg = SwcConfig.navApp(prefs).ifEmpty { SwcConfig.GOOGLE_MAPS }
        return try {
            activity.packageManager.getApplicationLabel(activity.packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) { "Choose…" }
    }

    private fun pickNavApp() {
        val apps = SwcActions.navApps(activity).ifEmpty { SwcActions.launcherApps(activity) }
        AlertDialog.Builder(activity)
            .setTitle("Navigation App")
            .setItems(apps.map { it.second }.toTypedArray()) { _, which ->
                SwcConfig.setNavApp(prefs, apps[which].first)
                navButton.text = navLabel()
            }.show()
    }

    private lateinit var switchButtons: List<Button>

    private fun switchLabel(n: Int): String {
        val pkg = SwcConfig.switchApp(prefs, n)
        return "$n: " + if (pkg.isEmpty()) "Choose…" else appLabel(pkg)
    }

    /** Opens the list for app 1, then app 2, if they haven't been chosen yet. */
    private fun pickMissingSwitchApp() {
        (1..2).firstOrNull { SwcConfig.switchApp(prefs, it).isEmpty() }?.let { pickSwitchApp(it, thenMissing = true) }
    }

    private fun pickSwitchApp(n: Int, thenMissing: Boolean = false) {
        // CarPi is left out: the wheel buttons don't act while it is on screen.
        val other = SwcConfig.switchApp(prefs, 3 - n)
        val apps = SwcActions.launcherApps(activity).filter { it.first != activity.packageName && it.first != other }
        AlertDialog.Builder(activity)
            .setTitle("Switch Between: App $n")
            .setItems(apps.map { it.second }.toTypedArray()) { _, which ->
                SwcConfig.setSwitchApp(prefs, n, apps[which].first)
                switchButtons[n - 1].text = switchLabel(n)
                if (thenMissing) pickMissingSwitchApp()
            }.show()
    }

    private fun rename(i: Int) {
        val edit = EditText(activity).apply { setText(buttons[i].name); setSelectAllOnFocus(true) }
        AlertDialog.Builder(activity).setTitle("Button Name").setView(edit)
            .setPositiveButton("OK") { _, _ ->
                val n = edit.text.toString().trim()
                if (n.isNotEmpty()) update(i) { it.copy(name = n) }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun update(i: Int, f: (SwcButton) -> SwcButton) {
        buttons[i] = f(buttons[i]); save()
    }

    private fun save() {
        SwcConfig.save(prefs, buttons)
        SwcEngine.reload()
        buildRows()
    }

    // ---- Learning ----

    private fun startLearn(i: Int) {
        learning = i
        samples.clear()
        learnStarted = System.currentTimeMillis()
        SwcEngine.paused = true
        say(if (i < 0) "Let go of all buttons…" else "Press and hold ${buttons[i].name}…", false)
    }

    /** Waits for a steady reading (20 in a row within 0.03 V, about 0.7 s), then stores its average. */
    private fun learnStep(v: Float) {
        val i = learning ?: return
        if (System.currentTimeMillis() - learnStarted > 15000) { stopLearn("Nothing steady seen. Try again.", true); return }
        val idle = SwcConfig.idleVolts(prefs)
        // For a button, ignore the no-button level.
        if (i >= 0 && ((idle >= 0 && abs(v - idle) < 0.1f) || (idle < 0 && v > 3.2f))) { samples.clear(); return }
        if (samples.isNotEmpty() && abs(v - samples.average().toFloat()) > 0.03f) samples.clear()
        samples.add(v)
        if (samples.size < 20) return
        val level = samples.average().toFloat()
        if (i < 0) {
            SwcConfig.setIdleVolts(prefs, level)
            showIdle()
            SwcEngine.reload()
            stopLearn(String.format(Locale.UK, "No-button level learned: %.2f V", level), false)
        } else {
            val near = buttons.withIndex().firstOrNull { (j, b) -> j != i && b.learned && abs(b.volts - level) < 0.2f }
            update(i) { it.copy(volts = level) }
            stopLearn(String.format(Locale.UK, "%s learned: %.2f V", buttons[i].name, level) +
                (near?.let { " (close to ${it.value.name}: check it's the right button)" } ?: ""), near != null)
        }
    }

    private fun stopLearn(msg: String, bad: Boolean) {
        learning = null
        samples.clear()
        SwcEngine.paused = false
        say(msg, bad)
    }

    private fun showIdle() {
        val v = SwcConfig.idleVolts(prefs)
        idleText.text = if (v >= 0) String.format(Locale.UK, "%.2f", v) else "—"
    }

    private fun showStatus(connected: Boolean) {
        val plugged = SwcEngine.isPlugged
        status.text = when {
            connected -> "● Connected"
            plugged -> "Plugged in, needs permission"
            else -> "Board not plugged in"
        }
        status.setTextColor(activity.getColor(if (connected) R.color.ok else R.color.bad))
        allowButton.visibility = if (!connected && plugged) View.VISIBLE else View.GONE
    }

    private fun say(s: String, bad: Boolean) {
        message.text = s
        message.setTextColor(activity.getColor(if (bad) R.color.bad else R.color.text))
    }

    override fun onShown() { SwcEngine.addListener(onLive) }
    override fun onHidden() {
        SwcEngine.removeListener(onLive)
        if (learning != null) stopLearn("", false)
    }
}
