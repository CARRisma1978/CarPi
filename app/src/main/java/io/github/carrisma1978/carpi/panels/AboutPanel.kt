package io.github.carrisma1978.carpi.panels

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.widget.Toast
import io.github.carrisma1978.carpi.SettingsFile
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.carrisma1978.carpi.BuildConfig
import io.github.carrisma1978.carpi.R
import io.github.carrisma1978.carpi.Root
import io.github.carrisma1978.carpi.calls.CallLink
import io.github.carrisma1978.carpi.swc.SwcEngine
import kotlin.concurrent.thread

/** Who made it, version, what it is designed for, this device, thanks and source code (as CarPi Radio). */
class AboutPanel(activity: Activity) : Panel(activity) {
    private lateinit var rootStatus: TextView
    private lateinit var checkButton: Button
    private lateinit var deviceText: TextView
    @Volatile private var shown = false

    override fun createView(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        fun head(t: String) = addView(text(t, 18f, bold = true).apply { setPadding(0, dp(24), 0, dp(4)) })
        fun body(t: String) = text(t, 16f, dim = true).apply { setLineSpacing(0f, 1.15f) }.also { addView(it) }

        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // The night logo, see-through, on the navy page (720 × 240: 330 × 110 dp).
            addView(ImageView(activity).apply { setImageResource(R.drawable.carpi_logo) },
                LinearLayout.LayoutParams(dp(330), dp(110)))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), 0, 0, 0)
                addView(text("CarPi", 28f, bold = true))
                addView(text("Created by Adam Carr & Claude", 16f))
                addView(text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})  ·  " +
                        "built ${BuildConfig.BUILD_DATE}", 16f, dim = true))
            })
        })

        head("Designed for")
        body("Raspberry Pi 4 running LineageOS 24 (Android 17), 1024 × 600 touch screen\n" +
            "CarPiHAT V1.1: ignition, headlights, amp remote and fan\n" +
            "Waveshare 7HP-CAPQLED screen (USB backlight)\n" +
            "SparkFun Pro Micro RP2040 for the steering-wheel buttons\n" +
            "Hands-free calls with CarPi Link or Adam's Pixel 9 Pro App on the phone")

        head("This device")
        deviceText = body("")
        addView(text("Root", 16f).apply { setPadding(0, dp(6), 0, 0) })
        rootStatus = text("", 16f)
        addView(rootStatus)
        checkButton = Button(activity).apply {
            text = "Check root again"
            isAllCaps = false
            setOnClickListener { checkRoot() }
        }
        addView(checkButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        head("Thank you")
        body("Material Design icons by Google (Apache-2.0), for the call buttons\n" +
            "rotdrop/waveshare-ws170120-brightness, for the screen's USB backlight command\n" +
            "CircuitPython by Adafruit (MIT), on the steering-wheel board")

        head("Licence")
        body("CarPi is free software under the GNU GPL version 3.0. " +
            "It comes with ABSOLUTELY NO WARRANTY.\n" +
            "Source code: github.com/CARRisma1978/CarPi")

        // As in CarPi Radio: Export writes Download/CarPi-Settings.cfg, Import reads one back.
        head("Settings")
        body("Every CarPi setting, including Fan & power, in Download/${SettingsFile.NAME}")
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            fun small(t: String, onClick: () -> Unit) = Button(activity).apply {
                text = t; isAllCaps = false; textSize = 17f
                setOnClickListener { onClick() }
            }
            addView(small("Export settings") { exportSettings() },
                LinearLayout.LayoutParams(0, dp(56), 1f).apply { marginEnd = dp(10) })
            addView(small("Import settings") { pickImport() }, LinearLayout.LayoutParams(0, dp(56), 1f))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10); bottomMargin = dp(24) })
    }

    private fun exportSettings() = thread(isDaemon = true) {
        val msg = try {
            "Saved Download/${SettingsFile.save(activity, SettingsFile.exportText(activity))}"
        } catch (e: Exception) {
            android.util.Log.e("CarPi", "export failed", e)
            "Export failed: ${e.message}"
        }
        activity.runOnUiThread { Toast.makeText(activity, msg, Toast.LENGTH_LONG).show() }
    }

    private fun pickImport() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        try {
            @Suppress("DEPRECATION")
            activity.startActivityForResult(i, REQ_IMPORT)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(activity, "No file picker available", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != REQ_IMPORT || resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        thread(isDaemon = true) {
            val msg = try {
                val text = activity.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                val r = SettingsFile.importText(activity, text)
                "Loaded ${r.count} settings" + (r.confError?.let { ". Fan & power not saved: $it" } ?: "")
            } catch (e: Exception) {
                "Import failed: ${e.message}"
            }
            activity.runOnUiThread {
                Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
                activity.recreate()   // panels show the imported values
            }
        }
    }

    private companion object { const val REQ_IMPORT = 42 }

    override fun onShown() {
        shown = true
        deviceText.text = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} " +
            "(API ${Build.VERSION.SDK_INT})\n" +
            "Steering-wheel board: ${if (SwcEngine.isConnected) "connected" else "not connected"}\n" +
            "Phone: ${CallLink.status}"
        checkRoot()
    }

    override fun onHidden() {
        shown = false
    }

    private fun checkRoot() {
        rootStatus.setTextColor(activity.getColor(R.color.text_dim))
        rootStatus.text = "Checking… (if Magisk asks, tap Grant)"
        checkButton.isEnabled = false
        thread(isDaemon = true) {
            val ok = Root.isAvailable()
            activity.runOnUiThread {
                if (!shown) return@runOnUiThread
                checkButton.isEnabled = true
                rootStatus.setTextColor(activity.getColor(if (ok) R.color.ok else R.color.bad))
                rootStatus.text = if (ok) "Granted" else "Not available: allow CarPi in Magisk → Superuser"
            }
        }
    }
}
