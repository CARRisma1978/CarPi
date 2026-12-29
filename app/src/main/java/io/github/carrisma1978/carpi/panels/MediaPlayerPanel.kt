package io.github.carrisma1978.carpi.panels

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.R
import io.github.carrisma1978.carpi.media.MediaListener
import io.github.carrisma1978.carpi.media.MediaWatcher
import io.github.carrisma1978.carpi.media.Track
import io.github.carrisma1978.carpi.media.TrackPopup
import io.github.carrisma1978.carpi.media.VolumeWidget

/** Media player: track popup on/off, which player, position, time on screen, art, test; and the volume widget's look. */
class MediaPlayerPanel(activity: Activity) : Panel(activity) {
    private val prefs = Prefs(activity)
    private lateinit var nowText: TextView
    private lateinit var accessText: TextView
    private lateinit var accessButton: Button
    private lateinit var volPreview: View

    private val onTrack: (Track?) -> Unit = { t ->
        nowText.text = if (t == null) "Nothing playing yet."
                       else "${label(t.pkg)}: ${t.title}" + if (t.artist.isNotEmpty()) " – ${t.artist}" else ""
    }

    override fun createView(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL

        // Volume widget
        addView(text("Volume Widget", 18f, bold = true))
        addView(text("To add it, long-press the home screen → Widgets → CarPi. There are six layouts " +
            "and four icons; an icon opens a wide slider. These settings apply to all of them.",
            14f, dim = true))
        volPreview = VolumeWidget.views(activity).apply(activity, this)
        addView(volPreview, LinearLayout.LayoutParams(dp(400), dp(130)).apply { topMargin = dp(8); bottomMargin = dp(8) })
        stepRow(this, "Background", "0 % = clear, 100 % = solid black", "%", 0, 100, 10, prefs.volOpacity) {
            prefs.volOpacity = it; VolumeWidget.update(activity)
        }
        colourRow(this, { prefs.volBarColor }) { prefs.volBarColor = it; VolumeWidget.update(activity) }
        addView(text("Slider Position", 18f).apply { setPadding(0, dp(12), 0, dp(2)) })
        addView(RadioGroup(activity).apply {
            orientation = RadioGroup.HORIZONTAL
            listOf("Near the Top", "Centre", "Near the Bottom").forEachIndexed { i, name ->
                addView(radio(name, prefs.volSliderPosition == i) { prefs.volSliderPosition = i })
            }
        })
        stepRow(this, "Show Slider For", "After the last touch, when opened from an icon", "s", 2, 10, 1, prefs.volSliderSeconds) {
            prefs.volSliderSeconds = it
        }

        // Now playing
        addView(text("Now Playing", 18f, bold = true).apply { setPadding(0, dp(24), 0, 0) })
        nowText = text("Nothing playing yet.", 16f, dim = true).apply { setPadding(0, dp(2), 0, dp(8)) }
        addView(nowText)

        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            accessText = text("", 16f)
            addView(accessText, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            accessButton = Button(activity).apply {
                text = "Allow Access"
                isAllCaps = false
                textSize = 16f
                setOnClickListener { allowAccess() }
            }
            addView(accessButton)
        })

        addView(Switch(activity).apply {
            text = "Show a Popup When the Track Changes"
            textSize = 18f
            setTextColor(activity.getColor(R.color.text))
            isChecked = prefs.popupOn
            setPadding(0, dp(10), 0, dp(4))
            setOnCheckedChangeListener { _, on -> prefs.popupOn = on }
        })
        addView(text("Not shown while the player itself is on screen.", 14f, dim = true))

        // Player
        addView(text("Player", 18f, bold = true).apply { setPadding(0, dp(18), 0, dp(2)) })
        val players = listOf("" to "Any Player") + playerApps().map { it to label(it) }
        addView(RadioGroup(activity).apply {
            orientation = RadioGroup.VERTICAL
            players.forEach { (pkg, name) ->
                addView(radio(name, prefs.popupPlayer == pkg) { prefs.popupPlayer = pkg })
            }
        })

        // Position
        addView(text("Position", 18f, bold = true).apply { setPadding(0, dp(18), 0, dp(2)) })
        addView(RadioGroup(activity).apply {
            orientation = RadioGroup.HORIZONTAL
            listOf("Near the Top", "Centre", "Near the Bottom").forEachIndexed { i, name ->
                addView(radio(name, prefs.popupPosition == i) { prefs.popupPosition = i })
            }
        })

        // Time on screen
        var secs = prefs.popupSeconds.coerceIn(2, 10)
        val secsText = text("$secs s", 22f, bold = true).apply { gravity = Gravity.CENTER }
        fun change(d: Int) {
            val n = (secs + d).coerceIn(2, 10)
            if (n != secs) { secs = n; secsText.text = "$n s"; prefs.popupSeconds = n }
        }
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, dp(4))
            addView(text("Show For", 18f), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(Button(activity).apply { text = "−"; textSize = 18f; setOnClickListener { change(-1) } },
                LinearLayout.LayoutParams(dp(64), dp(52)))
            addView(secsText, LinearLayout.LayoutParams(dp(90), WRAP_CONTENT))
            addView(Button(activity).apply { text = "+"; textSize = 18f; setOnClickListener { change(1) } },
                LinearLayout.LayoutParams(dp(64), dp(52)))
        })

        // Width: slider in 5 % steps, test popup shown on release
        val steps = (TrackPopup.MAX_WIDTH - TrackPopup.MIN_WIDTH) / 5
        val widthText = text("", 22f, bold = true).apply { gravity = Gravity.CENTER }
        fun pct(i: Int) = TrackPopup.MIN_WIDTH + i * 5
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(4))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(text("Width", 18f))
                addView(text("Of the screen", 13f, dim = true))
            }, LinearLayout.LayoutParams(dp(130), WRAP_CONTENT))
            addView(SeekBar(activity).apply {
                max = steps
                progress = ((prefs.popupWidth.coerceIn(TrackPopup.MIN_WIDTH, TrackPopup.MAX_WIDTH) - TrackPopup.MIN_WIDTH) / 5)
                widthText.text = "${pct(progress)} %"
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                        widthText.text = "${pct(p)} %"
                        prefs.popupWidth = pct(p)
                    }
                    override fun onStartTrackingTouch(sb: SeekBar) {}
                    override fun onStopTrackingTouch(sb: SeekBar) = testPopup()
                })
            }, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(widthText, LinearLayout.LayoutParams(dp(90), WRAP_CONTENT))
        })

        addView(Switch(activity).apply {
            text = "Show Album Art"
            textSize = 18f
            setTextColor(activity.getColor(R.color.text))
            isChecked = prefs.popupArt
            setPadding(0, dp(6), 0, dp(6))
            setOnCheckedChangeListener { _, on -> prefs.popupArt = on }
        })

        addView(Button(activity).apply {
            text = "Show Test Popup"
            isAllCaps = false
            textSize = 18f
            setOnClickListener { testPopup() }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(12) })
    }

    /** Shows the popup with the current track (or a sample), loading its art first. */
    private fun testPopup() {
        val t = MediaWatcher.nowPlaying
            ?: Track(activity.packageName, "Test track", "CarPi", "Popup test", null)
        Thread {
            val withArt = MediaWatcher.withArt(activity, t)
            activity.runOnUiThread { TrackPopup.show(activity, withArt) }
        }.start()
    }

    private fun radio(name: String, checked: Boolean, onPick: () -> Unit) = RadioButton(activity).apply {
        id = View.generateViewId()
        text = name
        textSize = 17f
        setTextColor(activity.getColor(R.color.text))
        isChecked = checked
        setPadding(dp(4), dp(4), dp(16), dp(4))
        setOnCheckedChangeListener { _, on -> if (on) onPick() }
    }

    /** Installed apps that offer media browsing (music players), plus players seen playing. */
    private fun playerApps(): List<String> {
        val pm = activity.packageManager
        val browsers = pm.queryIntentServices(Intent("android.media.browse.MediaBrowserService"), 0)
            .map { it.serviceInfo.packageName }
        return (browsers + prefs.seenPlayers)
            .filter { it != activity.packageName }
            .filter { it !in io.github.carrisma1978.carpi.media.MediaWatcher.IGNORED }
            .filter { installed(it) }
            .distinct()
            .sortedBy { label(it).lowercase() }
    }

    private fun installed(pkg: String) = try {
        activity.packageManager.getApplicationInfo(pkg, 0); true
    } catch (_: PackageManager.NameNotFoundException) { false }

    private fun label(pkg: String): String = try {
        activity.packageManager.getApplicationLabel(activity.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) { pkg }

    private fun showAccess() {
        val ok = MediaListener.allAllowed(activity)
        accessText.text = if (ok) "Access: allowed" else "Access: not allowed yet (needed to read the player and show the popup)"
        accessText.setTextColor(activity.getColor(if (ok) R.color.ok else R.color.bad))
        accessButton.visibility = if (ok) View.GONE else View.VISIBLE
    }

    private fun allowAccess() {
        accessText.text = "Allowing…"
        Thread {
            MediaListener.grantAccess(activity)
            Thread.sleep(800)
            activity.runOnUiThread { showAccess() }
        }.start()
    }

    override fun onShown() {
        showAccess()
        MediaWatcher.addListener(onTrack)
        VolumeWidget.onChange = { VolumeWidget.views(activity).reapply(activity, volPreview) }
        VolumeWidget.update(activity)
    }

    override fun onHidden() {
        MediaWatcher.removeListener(onTrack)
        VolumeWidget.onChange = null
    }
}
