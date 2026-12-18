package io.github.carrisma1978.carpilink

import android.Manifest
import android.app.Activity
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.annotation.SuppressLint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** Test screen: permissions, call-companion status, pairing with the car, and an event log. */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var logView: TextView
    private val refresh: () -> Unit = { update() }

    private val perms = arrayOf(
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.ANSWER_PHONE_CALLS,
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.POST_NOTIFICATIONS,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 3, pad, pad)
        }
        col.addView(TextView(this).apply { text = "CarPi Link"; textSize = 22f })
        status = TextView(this).apply { textSize = 16f; setPadding(0, pad, 0, pad) }
        col.addView(status)
        col.addView(button("Allow permissions") { requestPermissions(perms, 1) })
        col.addView(button("Pair with the car (companion)") { associate() })
        col.addView(button("Allow running in the background") {
            @SuppressLint("BatteryLife")
            val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            try { startActivity(i) } catch (e: Exception) { CallControl.log("Could not open the battery setting") }
        })
        col.addView(Switch(this).apply {
            text = "Speaker for outgoing calls (while linked to the car)"
            textSize = 16f
            isChecked = CallControl.speakerOutgoing(this@MainActivity)
            setPadding(0, pad, 0, 0)
            setOnCheckedChangeListener { _, on -> CallControl.setSpeakerOutgoing(this@MainActivity, on) }
        })
        col.addView(TextView(this).apply {
            text = "Calls are shown on CarPi while the car is connected."
            textSize = 14f; setPadding(0, pad, 0, pad)
        })
        logView = TextView(this).apply { textSize = 13f; setTextIsSelectable(true) }
        col.addView(logView)
        setContentView(ScrollView(this).apply { addView(col) })
        LinkService.start(this)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    }

    override fun onResume() {
        super.onResume()
        CallControl.addListener(refresh)
        update()
    }

    override fun onPause() {
        CallControl.removeListener(refresh)
        super.onPause()
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) = update()

    private fun update() {
        val missing = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            .map { it.substringAfterLast('.') }
        val cdm = getSystemService(CompanionDeviceManager::class.java)
        val paired = try {
            if (Build.VERSION.SDK_INT >= 33) cdm.myAssociations.map { it.displayName ?: it.deviceMacAddress?.toString() ?: "?" }
            else @Suppress("DEPRECATION") cdm.associations
        } catch (e: Exception) { emptyList<String>() }
        status.text = buildString {
            append("Permissions: ").append(if (missing.isEmpty()) "all allowed" else "missing ${missing.joinToString()}")
            append("\nCall companion: ").append(if (CallControl.companionAllowed(this@MainActivity)) "ALLOWED" else "not allowed")
            append("\nPaired as companion: ").append(if (paired.isEmpty()) "none" else paired.joinToString())
            append("\nBackground: ").append(
                if (getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) "unrestricted"
                else "battery optimised (tap Allow running in the background)")
            append("\nCar link: ").append(LinkService.status)
        }
        logView.text = CallControl.log.joinToString("\n")
    }

    /** Companion pairing with the watch profile, which may give "manage ongoing calls". */
    private fun associate() {
        val req = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().build())
            .setDeviceProfile(AssociationRequest.DEVICE_PROFILE_WATCH)
            .setSingleDevice(false)
            .build()
        val cdm = getSystemService(CompanionDeviceManager::class.java)
        cdm.associate(req, object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(sender: IntentSender) = launch(sender)
            @Deprecated("Deprecated in Java")
            override fun onDeviceFound(sender: IntentSender) = launch(sender)
            override fun onAssociationCreated(info: AssociationInfo) {
                CallControl.log("Paired as companion: ${info.displayName ?: info.deviceMacAddress}")
                update()
            }
            override fun onFailure(error: CharSequence?) {
                CallControl.log("Companion pairing failed: $error")
            }
        }, null)
    }

    private fun launch(sender: IntentSender) {
        try { startIntentSenderForResult(sender, 2, null, 0, 0, 0) }
        catch (e: Exception) { CallControl.log("Could not open the pairing screen: ${e.message}") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == 2) CallControl.log(if (resultCode == RESULT_OK) "Pairing screen: done" else "Pairing screen: cancelled")
        update()
    }
}
