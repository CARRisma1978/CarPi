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
import io.github.carrisma1978.carpi.startup.BootAnimView
import io.github.carrisma1978.carpi.startup.BootAnimation
import io.github.carrisma1978.carpi.startup.StartupSound
import kotlin.concurrent.thread

/**
 * Boot: the boot animation (LineageOS's own, built-in ones or a file, via a Magisk module),
 * then the start-up sound: on/off, the sound (notification sounds or a file), its volume,
 * wait after the amp.
 */
class StartupSoundPanel(activity: Activity) : Panel(activity) {
    private val prefs = Prefs(activity)
    private lateinit var soundText: TextView
    private lateinit var animText: TextView
    private lateinit var animPreview: BootAnimView
    private var chosenAnim: BootAnimation.Choice? = null
    private lateinit var useRow: LinearLayout
    /** The one being previewed before it is used (null = showing the chosen one). */
    private var previewing: BootAnimation.Choice? = null
    private var previewFile: java.io.File? = null
    /** A new file being previewed: kept as "your file" only when it is used. */
    private var pendingName: String? = null

    override fun createView(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL

        // ----- Boot animation -----
        addView(text("Boot animation", 20f, bold = true))
        animText = text("…", 16f)
        addView(animText)
        animPreview = BootAnimView(activity)
        addView(animPreview, LinearLayout.LayoutParams(dp(480), dp(281)).apply { topMargin = dp(8) })
        addView(text("Preview: the black box is the whole screen.", 14f, dim = true))
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
            addView(button("Choose an animation…") { chooseAnimation() })
            addView(button("Play on screen") { playOnScreen() },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
        })
        // Shown while previewing one that isn't chosen yet.
        useRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
            visibility = View.GONE
            addView(button("Use this animation") { usePreviewed() })
            addView(button("Cancel") { cancelPreview() },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
        }
        addView(useRow)
        loadAnimation()

        // ----- Start-up sound -----
        addView(text("Start-up sound", 20f, bold = true).apply { setPadding(0, dp(28), 0, 0) })
        addView(Switch(activity).apply {
            text = "Play a sound when CarPi starts"
            textSize = 18f
            setTextColor(activity.getColor(R.color.text))
            isChecked = prefs.startupOn
            setPadding(0, dp(4), 0, dp(4))
            setOnCheckedChangeListener { _, on -> prefs.startupOn = on }
        })
        addView(text("Plays once the amp is on (the script switches it on after start-up), through the DAC+.",
            14f, dim = true))

        addView(text("Sound", 18f, bold = true).apply { setPadding(0, dp(18), 0, dp(2)) })
        soundText = text("", 16f)
        addView(soundText)
        showSound()
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
            addView(button("Choose a sound…") { chooseSound() })
            addView(button("Choose a file…") { chooseFile() },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
            addView(button("Play / stop") {
                if (StartupSound.isPlaying) StartupSound.stop(activity)
                else StartupSound.play(activity, prefs.startupUri, prefs.startupVolume)
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
        })

        addView(stepper("Volume", "Just for the start-up sound; the media volume is put back after.",
            prefs.startupVolume, 5, 100, 5, "%") { prefs.startupVolume = it })
        addView(stepper("Wait after the amp comes on", "Gives the amp time to be ready.",
            prefs.startupDelay, 0, 10, 1, "s") { prefs.startupDelay = it })

        if (StartupSound.lastPlayed.isNotEmpty()) {
            addView(text("Last played at start-up: ${StartupSound.lastPlayed}", 14f, dim = true)
                .apply { setPadding(0, dp(18), 0, 0) })
            if (StartupSound.lastResult.isNotEmpty())
                addView(text("Result: ${StartupSound.lastResult}", 14f, dim = true))
        }
    }

    override fun onHidden() { StartupSound.stop(activity); animPreview.stop() }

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
        val labels = (choices.map { it.name } + "Choose a file…").toTypedArray()
        val current = choices.indexOfFirst { it.id == chosenAnim?.id }
        var dialog: AlertDialog? = null
        dialog = AlertDialog.Builder(activity)
            .setTitle("Boot animation")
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

    // ----- start-up sound -----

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
        val v = text("$value $unit", 22f, bold = true).apply { gravity = Gravity.CENTER }
        fun change(d: Int) {
            val n = (value + d).coerceIn(min, max)
            if (n != value) { value = n; v.text = "$n $unit"; save(n) }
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
            .setTitle("Choose a sound (tap to hear it)")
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
        try { activity.startActivityForResult(i, REQUEST_FILE) }
        catch (e: Exception) { toast("No file picker on this device") }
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
        const val MAX_FILE_BYTES = 20L * 1024 * 1024
    }
}
