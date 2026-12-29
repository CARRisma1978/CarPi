package io.github.carrisma1978.carpi.panels

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.R
import io.github.carrisma1978.carpi.Root
import io.github.carrisma1978.carpi.startup.BootApps
import io.github.carrisma1978.carpi.startup.BootAnimView
import io.github.carrisma1978.carpi.startup.BootAnimation
import io.github.carrisma1978.carpi.startup.FastBoot
import io.github.carrisma1978.carpi.startup.StorageClean
import io.github.carrisma1978.carpi.startup.StartupSound
import io.github.carrisma1978.carpi.startup.StartupSpeech
import kotlin.concurrent.thread

/**
 * Boot: Faster Start-up (see [FastBoot]), Storage Clean-up (see [StorageClean]), the boot animation (LineageOS's own, built-in ones or a file, via a Magisk module),
 * then Start-up apps (which apps' boot receivers may run, see [BootApps]),
 * then the start-up sound: on/off, the sound (notification sounds or a file), its volume,
 * wait after the amp.
 */
class StartupSoundPanel(activity: Activity) : Panel(activity) {
    private val prefs = Prefs(activity)
    private lateinit var soundText: TextView
    private lateinit var voiceText: TextView
    private lateinit var modeButton: Button
    private lateinit var animText: TextView
    private lateinit var animPreview: BootAnimView
    private var chosenAnim: BootAnimation.Choice? = null
    private lateinit var useRow: LinearLayout
    /** The one being previewed before it is used (null = showing the chosen one). */
    private var previewing: BootAnimation.Choice? = null
    private var previewFile: java.io.File? = null
    /** A new file being previewed: kept as "your file" only when it is used. */
    private var pendingName: String? = null
    private lateinit var fastSwitch: Switch
    private lateinit var fastText: TextView
    private lateinit var cleanSwitch: Switch
    private lateinit var cleanOften: Button
    private lateinit var cleanLast: TextView
    private lateinit var cleanRun: Button
    private lateinit var appsText: TextView
    private lateinit var timesText: TextView
    private var apps: List<BootApps.App> = emptyList()
    private var starts: BootApps.Starts? = null

    override fun createView(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL

        // ----- Faster start-up -----
        fastSwitch = Switch(activity).apply {
            text = "Faster Start-up"
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(activity.getColor(R.color.text))
            isEnabled = false   // until the setting has been read
        }
        addView(fastSwitch, LinearLayout.LayoutParams(dp(480), WRAP_CONTENT))
        fastText = text(FAST_HINT, 14f, dim = true)
        addView(fastText)
        loadFast()

        // ----- Boot animation -----
        addView(text("Boot Animation", 20f, bold = true).apply { setPadding(0, dp(28), 0, 0) })
        animText = text("…", 16f)
        addView(animText)
        animPreview = BootAnimView(activity)
        addView(animPreview, LinearLayout.LayoutParams(dp(480), dp(281)).apply { topMargin = dp(8) })
        addView(text("Preview: the black box is the whole screen.", 14f, dim = true))
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
            addView(button("Choose an Animation…") { chooseAnimation() })
            addView(button("Play on Screen") { playOnScreen() },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
        })
        // Shown while previewing one that isn't chosen yet.
        useRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
            visibility = View.GONE
            addView(button("Use This Animation") { usePreviewed() })
            addView(button("Cancel") { cancelPreview() },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
        }
        addView(useRow)
        loadAnimation()

        // ----- Storage clean-up -----
        cleanSwitch = Switch(activity).apply {
            text = "Storage Clean-up"
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(activity.getColor(R.color.text))
            setPadding(0, dp(28), 0, 0)
            isEnabled = false   // until the setting has been read
        }
        addView(cleanSwitch, LinearLayout.LayoutParams(dp(480), WRAP_CONTENT))
        addView(text(CLEAN_HINT, 14f, dim = true))
        addView(text("Android's default: on, every 3 days.", 14f, dim = true))
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
            addView(text("Run at Start-up Every", 17f))
            cleanOften = button("…") { chooseCleanOften() }.apply { isEnabled = false }
            addView(cleanOften, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
            cleanRun = button("Run Now") { runClean() }
            addView(cleanRun, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
        })
        cleanLast = text("", 14f, dim = true)
        addView(cleanLast)
        StorageClean.onChange = { loadClean() }
        loadClean()

        // ----- Start-up apps -----
        addView(text("Start-up Apps", 20f, bold = true).apply { setPadding(0, dp(28), 0, 0) })
        appsText = text("…", 16f)
        addView(appsText)
        timesText = text("", 14f, dim = true).apply { visibility = View.GONE }
        addView(timesText)
        addView(button("Choose Apps…") { chooseApps() },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        addView(text("Changes take effect at the next start-up. Apps still work normally when you open them.",
            14f, dim = true))
        loadApps()
        recordSoon(0)   // e.g. after an import: the recording may not match the message

        // ----- Start-up sound and message -----
        addView(text("Start-up Sound and Message", 20f, bold = true).apply { setPadding(0, dp(28), 0, 0) })
        addView(text("Played once the amp is on (the script switches it on after start-up), through the DAC+.",
            14f, dim = true))
        modeButton = button(modeLabel(prefs.startupMode) + "  ▾") { chooseMode() }
        addView(modeButton, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(8) })

        addView(text("Sound", 18f, bold = true).apply { setPadding(0, dp(18), 0, dp(2)) })
        soundText = text("", 16f)
        addView(soundText)
        showSound()
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
            addView(button("Choose a Notification…") { chooseSound() })
            addView(button("Choose a File…") { chooseFile() },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
            addView(button("Play / Stop") {
                if (StartupSound.isPlaying) StartupSound.stop(activity)
                else StartupSound.play(activity, prefs.startupUri, prefs.startupVolume)
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
        })

        addView(text("Message", 18f, bold = true).apply { setPadding(0, dp(18), 0, dp(2)) })
        addView(android.widget.EditText(activity).apply {
            setText(prefs.startupMessage)
            textSize = 17f
            setTextColor(activity.getColor(R.color.text))
            setSingleLine(true)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { prefs.startupMessage = s?.toString() ?: ""; recordSoon() }
            })
        }, LinearLayout.LayoutParams(dp(520), WRAP_CONTENT))
        addView(Switch(activity).apply {
            text = "Start With \"Good Morning / Afternoon / Evening\""
            textSize = 17f
            setTextColor(activity.getColor(R.color.text))
            isChecked = prefs.startupGreeting
            setPadding(0, dp(6), 0, dp(2))
            setOnCheckedChangeListener { _, on -> prefs.startupGreeting = on }
        })
        addView(text("Only once the clock has been set by the network; otherwise the greeting is left out.",
            14f, dim = true))
        voiceText = text("Voice: …", 16f).apply { setPadding(0, dp(10), 0, 0) }
        addView(voiceText)
        showVoice()
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
            addView(button("Choose a Voice…") { chooseVoice() })
            addView(button("Say It") { sayIt() },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
        })
        addView(text("Speed and pitch follow Android's Settings → Text-to-speech output.", 14f, dim = true))

        addView(stepper("Volume", "1 to 25, for the sound and the message; the media volume is put back after.",
            (prefs.startupVolume + 2) / 4, 1, 25, 1, "") { prefs.startupVolume = it * 4 })
        addView(stepper("Wait After the Amp Comes On", "Gives the amp time to be ready.",
            prefs.startupDelay, 0, 10, 1, "s") { prefs.startupDelay = it })

        if (StartupSound.lastPlayed.isNotEmpty()) {
            addView(text("Last played at start-up: ${StartupSound.lastPlayed}", 14f, dim = true)
                .apply { setPadding(0, dp(18), 0, 0) })
            if (StartupSound.lastResult.isNotEmpty())
                addView(text("Result: ${StartupSound.lastResult}", 14f, dim = true))
        }
    }

    override fun onHidden() { StorageClean.onChange = null; StartupSound.stop(activity); StartupSpeech.stop(); animPreview.stop(); recordSoon(0) }

    // ----- faster start-up -----

    /** Shows what /boot/cmdline.txt really says (a system update can put the old file back). */
    private fun loadFast() = thread(isDaemon = true) {
        val s = FastBoot.state()
        activity.runOnUiThread {
            fastSwitch.setOnCheckedChangeListener(null)
            fastSwitch.isChecked = s.on == true
            fastSwitch.isEnabled = s.on != null
            fastText.text = if (s.on != null) FAST_HINT else "Not available: ${s.problem}."
            fastSwitch.setOnCheckedChangeListener { _, on -> setFast(on) }
        }
    }

    private fun setFast(on: Boolean) {
        fastSwitch.isEnabled = false
        thread(isDaemon = true) {
            val err = FastBoot.set(on)
            activity.runOnUiThread {
                toast(if (err != null) "Could not change it: $err"
                    else "Faster Start-up ${if (on) "on" else "off"} from the next start-up")
                loadFast()
            }
        }
    }

    // ----- storage clean-up -----

    /** Shows Android's real setting and when it last ran. */
    private fun loadClean() {
        cleanRun.isEnabled = !StorageClean.running
        if (StorageClean.running) cleanLast.text = "Running now… Leave the ignition on until it has finished."
        thread(isDaemon = true) {
            val s = StorageClean.state()
            activity.runOnUiThread {
                val days = s.days
                cleanSwitch.setOnCheckedChangeListener(null)
                cleanSwitch.isChecked = days != null && days > 0
                cleanSwitch.isEnabled = days != null
                cleanSwitch.setOnCheckedChangeListener { _, on -> setClean(if (on) StorageClean.daysWhenOn(prefs) else 0) }
                cleanOften.text = StorageClean.label(if (days != null && days > 0) days else StorageClean.daysWhenOn(prefs)) + "  ▾"
                cleanOften.isEnabled = days != null && days > 0
                if (!StorageClean.running) cleanLast.text = when {
                    days == null -> "Not available: no root access."
                    s.lastRun == null -> "Last run: not known"
                    else -> {
                        val d = java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.UK)
                        "Last run: ${d.format(s.lastRun)}" + (s.tookSeconds?.let { if (it > 0) " (took $it s)" else " (took under a second)" } ?: "") +
                            if (days > 0) ". Next: first start-up after ${d.format(s.lastRun + days * 86_400_000L)}."
                            else ". Off: use Run Now once in a while."
                    }
                }
            }
        }
    }

    private fun setClean(days: Int) {
        cleanSwitch.isEnabled = false
        thread(isDaemon = true) {
            val err = StorageClean.set(days)
            if (err == null) StorageClean.save(prefs, days)
            activity.runOnUiThread {
                if (err != null) toast("Could not change it: $err")
                loadClean()
            }
        }
    }

    private fun chooseCleanOften() {
        android.app.AlertDialog.Builder(activity)
            .setTitle("Run at Start-up Every")
            .setItems(StorageClean.CHOICES.map { it.second }.toTypedArray()) { _, which ->
                setClean(StorageClean.CHOICES[which].first)
            }.show()
    }

    private fun runClean() {
        android.app.AlertDialog.Builder(activity)
            .setTitle("Run Storage Clean-up Now?")
            .setMessage("It takes about a minute. The Pi may be slow and music may skip. Leave the ignition on until it has finished.")
            .setPositiveButton("Run Now") { _, _ -> StorageClean.run(activity) }
            .setNegativeButton("Cancel", null).show()
    }

    // ----- boot animation -----

    /** Reads what is chosen (root) and shows it with its preview. */
    private fun loadAnimation() = thread(isDaemon = true) {
        val s = BootAnimation.state(activity)
        val f = BootAnimation.fileFor(activity, s.chosen)
        activity.runOnUiThread {
            chosenAnim = s.chosen
            previewing = null; previewFile = null; pendingName = null
            useRow.visibility = View.GONE
            animText.text = s.chosen.name + if (s.inUse) "  (in use)" else "  (from the next start-up)"
            animPreview.play(f, "No preview available")
        }
    }

    /** Shows [c] ([file]) in the preview, not yet chosen: Use this animation / Cancel. */
    private fun preview(c: BootAnimation.Choice, file: java.io.File?) {
        previewing = c; previewFile = file
        animText.text = "Preview: ${c.name}  (not chosen yet)"
        animPreview.play(file, "No preview available")
        useRow.visibility = View.VISIBLE
    }

    private fun usePreviewed() {
        val c = previewing ?: return
        val pending = pendingName
        val file = previewFile
        thread(isDaemon = true) {
            val err = try {
                if (pending != null && file != null) {
                    BootAnimation.keepCustom(activity, file, pending)
                    BootAnimation.apply(activity, BootAnimation.Choice("file", "Your file: $pending"))
                } else BootAnimation.apply(activity, c)
            } catch (e: Exception) { e.message ?: "could not keep the file" }
            activity.runOnUiThread {
                if (err != null) toast("Could not set it: $err")
                else toast("${c.name}: shows from the next start-up")
                loadAnimation()
            }
        }
    }

    private fun cancelPreview() = loadAnimation()

    /** CarPi's list: LineageOS's own, the built-in ones, your file; or choose a new file. */
    private fun chooseAnimation() {
        val choices = BootAnimation.choices(activity)
        val labels = (choices.map { it.name } + "Choose a File…").toTypedArray()
        val current = choices.indexOfFirst { it.id == chosenAnim?.id }
        var dialog: AlertDialog? = null
        dialog = AlertDialog.Builder(activity)
            .setTitle("Boot Animation")
            .setSingleChoiceItems(labels, current) { _, i ->
                dialog?.dismiss()
                when {
                    i == choices.size -> chooseAnimationFile()
                    choices[i].id == chosenAnim?.id -> cancelPreview()   // the chosen one: nothing to preview
                    else -> {
                        val c = choices[i]
                        thread(isDaemon = true) {
                            val f = BootAnimation.fileFor(activity, c)
                            activity.runOnUiThread { pendingName = null; preview(c, f) }
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun chooseAnimationFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
            // Opens in the boot-animations folder (made if missing) rather than Downloads.
            .putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,
                Uri.parse("content://com.android.externalstorage.documents/document/primary%3A" + BootAnimation.FOLDER))
        try { activity.startActivityForResult(i, REQUEST_ANIM) }
        catch (e: Exception) { toast("No file picker on this device") }
    }

    /** A bootanimation.zip of your own: checked (and repacked if needed), then previewed. */
    private fun onAnimationFile(uri: Uri) {
        val name = fileName(uri)
        toast("Checking $name…")
        thread(isDaemon = true) {
            val tmp = java.io.File(activity.cacheDir, "bootanim_in.zip")
            val ready = java.io.File(activity.cacheDir, "bootanim_pending.zip")
            val err = try {
                activity.contentResolver.openInputStream(uri)!!.use { input ->
                    tmp.outputStream().use { out ->
                        if (input.copyTo(out) > BootAnimation.MAX_BYTES) throw IllegalStateException("it is over 100 MB")
                    }
                }
                BootAnimation.prepare(tmp, ready)
            } catch (e: Exception) { e.message ?: "could not read it" }
            tmp.delete()
            activity.runOnUiThread {
                if (err != null) { ready.delete(); toast("Can't use $name: $err"); return@runOnUiThread }
                pendingName = name
                preview(BootAnimation.Choice("pending", "Your file: $name"), ready)
            }
        }
    }

    /** Android's own player, full screen, for 10 seconds: exactly as at start-up. */
    private fun playOnScreen() {
        // The one in the preview: being tried out, or the chosen one.
        val f = if (previewing != null) previewFile else chosenAnim?.let { BootAnimation.fileFor(activity, it) }
        if (f == null) { toast("Nothing to play yet"); return }
        toast("Playing for 10 seconds…")
        thread(isDaemon = true) {
            val err = BootAnimation.playOnScreen(f)
            if (err != null) activity.runOnUiThread { toast("Could not play it: $err") }
        }
    }

    // ----- start-up apps -----

    /** Reads the apps with boot receivers and the last start-up's times (root). */
    private fun loadApps() = thread(isDaemon = true) {
        // No times saved for this start-up yet (e.g. just installed): try the log now.
        if (BootApps.startsAreOld(activity)) try { BootApps.recordStarts(activity) } catch (_: Exception) {}
        val list = try { BootApps.list(activity) } catch (e: Exception) { emptyList() }
        val s = BootApps.starts(activity)
        activity.runOnUiThread { apps = list; starts = s; showAppsSummary() }
    }

    private fun showAppsSummary() {
        val on = apps.count { !it.system && it.on }
        val blocked = apps.count { !it.on }
        appsText.text = "$on apps start at boot · $blocked blocked by you"
        val s = starts
        if (s == null) timesText.visibility = View.GONE
        else {
            timesText.text = "Last start-up: home screen at ${s.homeAt.toInt()} s · " +
                "${s.firstMinute} apps started in the minute after it"
            timesText.visibility = View.VISIBLE
        }
    }

    private fun startedText(pkg: String): String? {
        val t = starts?.after?.get(pkg) ?: return null
        return if (t < 0) "started before the home screen" else "started ${t.toInt()} s after the home screen"
    }

    /** The tick list, in a pop-up. Ticked = may start at boot. */
    private fun chooseApps() {
        if (apps.isEmpty()) { toast("Still reading the apps…"); loadApps(); return }
        var showSystem = false
        var byTime = false
        val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val sortName = text("Name", 15f)
        val sortTime = text("Start Time", 15f)
        fun fill() {
            sortName.setTextColor(activity.getColor(if (byTime) R.color.text_dim else R.color.menu_selected))
            sortTime.setTextColor(activity.getColor(if (byTime) R.color.menu_selected else R.color.text_dim))
            rows.removeAllViews()
            var shown = apps.filter { showSystem || !it.system }
            if (byTime) shown = shown.sortedWith(compareBy({ starts?.after?.get(it.pkg) ?: Double.MAX_VALUE }, { it.label.lowercase() }))
            for (a in shown) rows.addView(appRow(a))
        }
        val top = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(4))
            addView(Switch(activity).apply {
                text = "Show System Apps"
                textSize = 15f
                setTextColor(activity.getColor(R.color.text))
                setOnCheckedChangeListener { _, on -> showSystem = on; fill() }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(text("Sort: ", 15f, dim = true))
            addView(sortName.apply { setPadding(dp(6), dp(8), dp(6), dp(8)); setOnClickListener { byTime = false; fill() } })
            addView(text("·", 15f, dim = true))
            addView(sortTime.apply { setPadding(dp(6), dp(8), dp(6), dp(8)); setOnClickListener { byTime = true; fill() } })
        }
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(top)
            addView(android.widget.ScrollView(activity).apply {
                addView(rows.apply { setPadding(dp(20), 0, dp(20), 0) })
            }, LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        fill()
        AlertDialog.Builder(activity)
            .setTitle("Start-up Apps")
            .setView(body)
            .setPositiveButton("Close", null)
            .setOnDismissListener { showAppsSummary() }
            .show()
            .window?.setLayout((activity.resources.displayMetrics.widthPixels * 0.7).toInt(),
                (activity.resources.displayMetrics.heightPixels * 0.92).toInt())
    }

    /** Icon, name, package (+ start time), warning lines, tick box. */
    private fun appRow(a: BootApps.App): View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(8), 0, dp(8))
        addView(android.widget.ImageView(activity).apply { setImageDrawable(a.icon) },
            LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(a.label, 17f))
            addView(text(listOfNotNull(a.pkg, startedText(a.pkg)).joinToString(" · "), 13f, dim = true))
            if (a.locked) addView(text("Required: CarPi's own start-up", 13f, dim = true))
            else {
                a.warning?.let { addView(text(it, 13f).apply { setTextColor(activity.getColor(R.color.warn)) }) }
                if (a.also.isNotEmpty()) addView(text("This also handles ${a.also.joinToString(", ")}: that will stop too",
                    13f).apply { setTextColor(activity.getColor(R.color.warn)) })
                if (a.hasWidget) addView(text("Has a widget on the home screen: it still starts for that",
                    13f).apply { setTextColor(activity.getColor(R.color.warn)) })
            }
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(android.widget.CheckBox(activity).apply {
            isChecked = a.on || a.locked
            isEnabled = !a.locked
            if (a.locked) alpha = 0.5f
            var quiet = false
            setOnCheckedChangeListener { box, on ->
                if (quiet) return@setOnCheckedChangeListener
                fun revert() { quiet = true; box.isChecked = !on; quiet = false }
                fun apply() = thread(isDaemon = true) {
                    val err = BootApps.setOn(activity, a, on)
                    activity.runOnUiThread {
                        quiet = true; box.isChecked = a.on; quiet = false
                        toast(err?.let { "${a.label}: $it" }
                            ?: if (a.on) "${a.label} will start at the next start-up"
                               else "${a.label} won't start at the next start-up")
                        showAppsSummary()
                    }
                }
                if (!on && a.warning != null) {
                    AlertDialog.Builder(activity)
                        .setTitle("Stop ${a.label} starting at boot?")
                        .setMessage(a.warning + if (a.also.isNotEmpty())
                            "\n\nThis also handles ${a.also.joinToString(", ")}: that will stop too." else "")
                        .setPositiveButton("Stop It") { _, _ -> apply() }
                        .setNegativeButton("Cancel") { _, _ -> revert() }
                        .setOnCancelListener { revert() }
                        .show()
                } else apply()
            }
        })
    }

    // ----- start-up sound and message -----

    private val modes = listOf(
        "off" to "Nothing",
        "sound" to "Sound Only",
        "message" to "Message Only",
        "sound_message" to "Sound, Then Message",
        "message_sound" to "Message, Then Sound",
    )

    private fun modeLabel(id: String) = modes.firstOrNull { it.first == id }?.second ?: "Nothing"

    private fun chooseMode() {
        val current = modes.indexOfFirst { it.first == prefs.startupMode }
        AlertDialog.Builder(activity)
            .setTitle("At Start-up, Play")
            .setSingleChoiceItems(modes.map { it.second }.toTypedArray(), current) { d, i ->
                prefs.startupMode = modes[i].first
                modeButton.text = modes[i].second + "  ▾"
                d.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showVoice() = thread(isDaemon = true) {
        val label = StartupSpeech.label(activity, prefs.startupVoice)
        activity.runOnUiThread { voiceText.text = "Voice: English (UK) · $label" }
    }

    /** English (UK) voices: tap one to hear it, OK to choose it. */
    private fun chooseVoice() {
        toast("Reading the voices…")
        thread(isDaemon = true) {
            val voices = StartupSpeech.voices(activity)
            activity.runOnUiThread {
                if (voices.isEmpty()) { toast("No English (UK) voices found"); return@runOnUiThread }
                val all = listOf(StartupSpeech.VoiceItem("", "Android's Default Voice")) + voices
                var picked = all.indexOfFirst { it.name == prefs.startupVoice }
                AlertDialog.Builder(activity)
                    .setTitle("Choose a Voice (Tap to Hear It)")
                    .setSingleChoiceItems(all.map { it.label }.toTypedArray(), picked) { _, i ->
                        picked = i
                        say(all[i].name)
                    }
                    .setPositiveButton("OK") { _, _ ->
                        StartupSpeech.stop()
                        if (picked >= 0) { prefs.startupVoice = all[picked].name; showVoice(); recordSoon(0) }
                    }
                    .setNegativeButton("Cancel") { _, _ -> StartupSpeech.stop() }
                    .setOnCancelListener { StartupSpeech.stop() }
                    .show()
            }
        }
    }

    /**
     * Plays the recording (exactly what start-up plays, and instant); if it isn't recorded yet,
     * records it first. Live speech hung for 60 s on the first try after a start-up.
     */
    private fun sayIt() {
        val message = prefs.startupMessage
        val voice = prefs.startupVoice
        val ready = StartupSpeech.recorded(activity, message, voice)
        if (!ready) toast("Recording the message…")
        thread(isDaemon = true) {
            val err = if (ready) null else StartupSpeech.record(activity, message, voice)
            val hour = if (prefs.startupGreeting && StartupSpeech.clockSet(activity))
                java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) else null
            val f = StartupSpeech.recordedFile(activity, hour)
            activity.runOnUiThread {
                when {
                    err != null -> toast("Could not record the message: $err")
                    f == null -> toast("No message to say")
                    else -> StartupSound.play(activity, android.net.Uri.fromFile(f).toString(), prefs.startupVolume)
                }
            }
        }
    }

    private val recorder = android.os.Handler(android.os.Looper.getMainLooper())
    private val recordNow = Runnable {
        val message = prefs.startupMessage
        val voice = prefs.startupVoice
        thread(isDaemon = true) {
            val err = StartupSpeech.record(activity, message, voice)
            if (err != null) activity.runOnUiThread { toast("Could not record the message: $err") }
        }
    }

    /**
     * Records the message to files (played at start-up, so there's no wait for Speech Services),
     * [delayMs] after the last change.
     */
    private fun recordSoon(delayMs: Long = 2_000) {
        recorder.removeCallbacks(recordNow)
        recorder.postDelayed(recordNow, delayMs)
    }

    /** Says the message (with the greeting, if on) in [voice], as at start-up. */
    private fun say(voice: String) = thread(isDaemon = true) {
        StartupSpeech.stop()
        val text = StartupSpeech.text(activity, prefs.startupMessage, prefs.startupGreeting)
        val err = StartupSpeech.speak(activity, text, voice, prefs.startupVolume)
        if (err != null && err != "speech did not finish") activity.runOnUiThread { toast("Could not say it: $err") }
    }

    private fun showSound() {
        soundText.text = prefs.startupName.ifEmpty { "None chosen yet" }
        soundText.setTextColor(activity.getColor(if (prefs.startupUri.isEmpty()) R.color.text_dim else R.color.text))
    }

    private fun button(label: String, onClick: () -> Unit) = Button(activity).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        setOnClickListener { onClick() }
    }

    /** Label + hint on the left, − value + on the right. */
    private fun stepper(
        title: String, hint: String, start: Int, min: Int, max: Int, step: Int, unit: String,
        save: (Int) -> Unit,
    ): View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(18), 0, 0)
        var value = start.coerceIn(min, max)
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(title, 18f, bold = true))
            addView(text(hint, 14f, dim = true))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val v = text("$value $unit".trim(), 22f, bold = true).apply { gravity = Gravity.CENTER }
        fun change(d: Int) {
            val n = (value + d).coerceIn(min, max)
            if (n != value) { value = n; v.text = "$n $unit".trim(); save(n) }
        }
        addView(button("−") { change(-step) }, LinearLayout.LayoutParams(dp(64), dp(52)))
        addView(v, LinearLayout.LayoutParams(dp(96), WRAP_CONTENT))
        addView(button("+") { change(step) }, LinearLayout.LayoutParams(dp(64), dp(52)))
    }

    /** CarPi's own list of Android's sounds: tap one to hear it, OK to choose it. */
    private fun chooseSound() {
        val sounds = StartupSound.systemSounds(activity)
        if (sounds.isEmpty()) { toast("No sounds found on this device"); return }
        val labels = sounds.map { it.title }.toTypedArray()
        var picked = sounds.indexOfFirst { it.uri == prefs.startupUri }
        AlertDialog.Builder(activity)
            .setTitle("Choose a Notification (Tap to Hear It)")
            .setSingleChoiceItems(labels, picked) { _, i ->
                picked = i
                StartupSound.play(activity, sounds[i].uri, prefs.startupVolume)
            }
            .setPositiveButton("OK") { _, _ ->
                StartupSound.stop(activity)
                if (picked >= 0) {
                    prefs.startupUri = sounds[picked].uri
                    prefs.startupName = labels[picked]
                    showSound()
                }
            }
            .setNegativeButton("Cancel") { _, _ -> StartupSound.stop(activity) }
            .setOnCancelListener { StartupSound.stop(activity) }
            .show()
    }

    /** A .wav, .ogg or .mp3 file of your own. */
    private fun chooseFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("audio/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/x-wav", "audio/wav", "audio/ogg", "audio/mpeg", "application/ogg"))
            // Opens in the Sounds folder (made if missing) rather than Downloads.
            .putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,
                Uri.parse("content://com.android.externalstorage.documents/document/primary%3A$SOUNDS_FOLDER"))
        thread(isDaemon = true) {
            Root.run("[ -d /sdcard/$SOUNDS_FOLDER ] || mkdir -p /sdcard/$SOUNDS_FOLDER")
            activity.runOnUiThread {
                try { activity.startActivityForResult(i, REQUEST_FILE) }
                catch (e: Exception) { toast("No file picker on this device") }
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK) return
        if (requestCode == REQUEST_ANIM) { data?.data?.let { onAnimationFile(it) }; return }
        if (requestCode != REQUEST_FILE) return
        val uri = data?.data ?: return
        // Copy it into CarPi's own storage: at start-up the Downloads/documents providers are
        // not ready yet ("setDataSource failed"), but CarPi's own files always are.
        val name = fileName(uri)
        thread(isDaemon = true) {
            val err = try {
                val ext = name.substringAfterLast('.', "mp3").lowercase().take(4)
                val dir = java.io.File(activity.filesDir, "startup").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }   // keep only the chosen one
                val dest = java.io.File(dir, "startup_sound.$ext")
                activity.contentResolver.openInputStream(uri)!!.use { input ->
                    dest.outputStream().use { out ->
                        if (input.copyTo(out) > MAX_FILE_BYTES) throw IllegalStateException("file is over 20 MB")
                    }
                }
                prefs.startupUri = android.net.Uri.fromFile(dest).toString()
                prefs.startupName = "File: $name"
                null
            } catch (e: Exception) { e.message ?: "could not copy the file" }
            activity.runOnUiThread {
                if (err != null) { toast("Could not use that file: $err"); return@runOnUiThread }
                showSound()
                StartupSound.play(activity, prefs.startupUri, prefs.startupVolume)
            }
        }
    }

    private fun fileName(uri: Uri): String = try {
        activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) { null } ?: uri.lastPathSegment ?: "sound"

    private fun toast(s: String) = android.widget.Toast.makeText(activity, s, android.widget.Toast.LENGTH_SHORT).show()

    private companion object {
        const val REQUEST_FILE = 41
        const val REQUEST_ANIM = 42
        const val SOUNDS_FOLDER = "Sounds"
        const val CLEAN_HINT = "Tidies the SD card's free space. Each time it runs, that start-up takes about a minute longer."
        const val FAST_HINT = "Stops the Pi sending its start-up log to the serial port. Takes effect at the next start-up."
        const val MAX_FILE_BYTES = 20L * 1024 * 1024
    }
}
