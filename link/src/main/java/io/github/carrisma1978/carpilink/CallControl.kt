package io.github.carrisma1978.carpilink

import android.app.AppOpsManager
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.ContactsContract.PhoneLookup
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Calls on the phone, reported to CarPi through [LinkService], and answered / ended on its
 * command. Main route: Android hands the call to [CallService] (call companion, allowed by
 * the companion pairing with the car), which can answer and switch to speaker. Fallback when
 * that is not allowed: [PhoneStateReceiver] + TelecomManager + setCommunicationDevice.
 */
object CallControl {
    const val TAG = "CarPiLink"

    private val main = Handler(Looper.getMainLooper())

    var service: CallService? = null
    var call: Call? = null
    private var acceptedByUs = false
    private var outgoing = false

    /** Outgoing calls go to the speaker while linked to the car (switch in the app; on by default). */
    fun speakerOutgoing(ctx: Context) =
        ctx.getSharedPreferences("carpilink", Context.MODE_PRIVATE).getBoolean("speaker_outgoing", true)
    fun setSpeakerOutgoing(ctx: Context, on: Boolean) =
        ctx.getSharedPreferences("carpilink", Context.MODE_PRIVATE).edit().putBoolean("speaker_outgoing", on).apply()

    /** Speaker for this call: answered from CarPi, or an outgoing call while the car is linked. */
    private fun wantSpeaker(ctx: Context) =
        acceptedByUs || (outgoing && LinkService.connected && speakerOutgoing(ctx))

    // What CarPi was last told, so it can be told again after reconnecting.
    private var state = "ENDED"          // RINGING, DIALING, ACTIVE, ENDED
    private var name = ""
    private var number = ""
    private var activeSince = 0L         // elapsedRealtime when the call became active

    // ----- event log shown in the app -----
    private val lines = ArrayDeque<String>()
    private val listeners = mutableSetOf<() -> Unit>()
    val log: List<String> get() = synchronized(lines) { lines.toList() }
    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    fun changed() = main.post { listeners.toList().forEach { it() } }

    fun log(msg: String) {
        Log.i(TAG, msg)
        val t = SimpleDateFormat("HH:mm:ss", Locale.UK).format(Date())
        synchronized(lines) {
            lines.addFirst("$t  $msg")
            while (lines.size > 60) lines.removeLast()
        }
        changed()
    }

    // ----- status -----
    /** True when Android lets CarPi Link manage ongoing calls (the companion route). */
    fun companionAllowed(ctx: Context): Boolean = try {
        val aom = ctx.getSystemService(AppOpsManager::class.java)
        aom.unsafeCheckOpNoThrow("android:manage_ongoing_calls", Process.myUid(), ctx.packageName) ==
            AppOpsManager.MODE_ALLOWED
    } catch (e: Exception) { false }

    private fun contactName(ctx: Context, number: String?): String? {
        if (number.isNullOrBlank()) return null
        return try {
            val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            ctx.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (e: Exception) { null }
    }

    // ----- telling CarPi -----
    private fun report(ctx: Context, newState: String, num: String? = null) {
        if (num != null || newState == "RINGING" || newState == "DIALING") {
            number = num ?: ""
            name = contactName(ctx, num) ?: ""
        }
        if (newState == "ACTIVE" && state != "ACTIVE") activeSince = SystemClock.elapsedRealtime()
        if (newState == state && newState != "ACTIVE") return
        state = newState
        log("Call: ${newState.lowercase()} ${name.ifEmpty { number }}")
        LinkService.start(ctx)
        LinkService.send(currentLine() ?: return)
    }

    /** The line that tells CarPi the current call, or null when there is none. */
    fun currentLine(): String? = when (state) {
        "ENDED" -> "ENDED"
        "ACTIVE" -> "ACTIVE\t$name\t$number\t${(SystemClock.elapsedRealtime() - activeSince) / 1000}"
        else -> "$state\t$name\t$number"
    }

    // ----- companion route (CallService) -----
    private val callback = object : Call.Callback() {
        override fun onStateChanged(c: Call, s: Int) {
            val ctx = service ?: return
            when (s) {
                Call.STATE_ACTIVE -> {
                    if (wantSpeaker(ctx)) speakerCompanion()
                    report(ctx, "ACTIVE")
                }
                Call.STATE_DISCONNECTED -> report(ctx, "ENDED")
            }
        }
    }

    fun onCallAdded(ctx: Context, c: Call) {
        val num = c.details.handle?.schemeSpecificPart
        call = c
        acceptedByUs = false
        outgoing = c.state in setOf(Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_NEW, Call.STATE_SELECT_PHONE_ACCOUNT)
        c.registerCallback(callback)
        if (wantSpeaker(ctx)) {
            speakerCompanion()
            log("Outgoing call: speaker on")
        }
        when (c.state) {
            Call.STATE_RINGING -> report(ctx, "RINGING", num)
            Call.STATE_ACTIVE -> report(ctx, "ACTIVE", num)
            Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_NEW, Call.STATE_SELECT_PHONE_ACCOUNT ->
                report(ctx, "DIALING", num)
        }
    }

    fun onCallRemoved(ctx: Context, c: Call) {
        c.unregisterCallback(callback)
        if (call == c) call = null
        if (call == null) report(ctx, "ENDED")
    }

    fun onAudioState(s: CallAudioState?) {
        s ?: return
        log("Audio: ${routeName(s.route)}")
    }

    private fun speakerCompanion() {
        val s = service ?: return
        s.setAudioRoute(CallAudioState.ROUTE_SPEAKER)
    }

    // ----- fallback route (PhoneStateReceiver), only when the companion route is not allowed -----
    fun phoneState(ctx: Context, s: String?, num: String?) {
        if (call != null || companionAllowed(ctx)) return
        when (s) {
            "RINGING" -> if (num != null) report(ctx, "RINGING", num)
            "OFFHOOK" -> {
                if (acceptedByUs) main.postDelayed({ speakerFallback(ctx) }, 1500)
                report(ctx, "ACTIVE", num)
            }
            "IDLE" -> { acceptedByUs = false; report(ctx, "ENDED") }
        }
    }

    private fun speakerFallback(ctx: Context) {
        val am = ctx.getSystemService(AudioManager::class.java)
        val spk = am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        val ok = try { spk != null && am.setCommunicationDevice(spk) } catch (e: Exception) { false }
        log("Speaker (fallback): ${if (ok) "accepted" else "refused"}")
    }

    // ----- commands from CarPi -----
    fun accept(ctx: Context) {
        acceptedByUs = true
        val c = call
        if (c != null) {
            if (c.state == Call.STATE_RINGING) c.answer(VideoProfile.STATE_AUDIO_ONLY)
        } else try {
            @Suppress("DEPRECATION")
            ctx.getSystemService(TelecomManager::class.java).acceptRingingCall()
        } catch (e: SecurityException) { log("Answer refused: ${e.message}") }
    }

    fun decline(ctx: Context) {
        val c = call
        if (c != null) {
            if (c.state == Call.STATE_RINGING) c.reject(false, null) else c.disconnect()
        } else try {
            @Suppress("DEPRECATION")
            ctx.getSystemService(TelecomManager::class.java).endCall()
        } catch (e: SecurityException) { log("End call refused: ${e.message}") }
    }

    private fun routeName(r: Int) = when (r) {
        CallAudioState.ROUTE_SPEAKER -> "speaker"; CallAudioState.ROUTE_EARPIECE -> "earpiece"
        CallAudioState.ROUTE_BLUETOOTH -> "Bluetooth"; CallAudioState.ROUTE_WIRED_HEADSET -> "headset"
        else -> r.toString()
    }
}
