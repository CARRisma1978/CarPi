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
import io.github.carrisma1978.carpi.startup.StartupSound
import kotlin.concurrent.thread

/** Start-up sound: on/off, the sound (Android's sounds or a file), its volume, wait after the amp. */
class StartupSoundPanel(activity: Activity) : Panel(activity) {
    private val prefs = Prefs(activity)
    private lateinit var soundText: TextView

    override fun createView(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL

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

    override fun onHidden() { StartupSound.stop(activity) }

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
        val labels = sounds.map { "${it.group}: ${it.title}" }.toTypedArray()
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
        if (requestCode != REQUEST_FILE || resultCode != Activity.RESULT_OK) return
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
        const val MAX_FILE_BYTES = 20L * 1024 * 1024
    }
}
