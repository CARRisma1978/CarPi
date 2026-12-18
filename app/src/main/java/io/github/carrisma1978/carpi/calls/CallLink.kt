package io.github.carrisma1978.carpi.calls

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.github.carrisma1978.carpi.Root
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Bluetooth link to CarPi Link on the phone (classic RFCOMM; CarPi listens, the phone connects).
 * Lines, tab separated:
 *   phone → car: HELLO model, RINGING name number, DIALING name number,
 *                ACTIVE name number seconds, ENDED, PONG
 *   car → phone: ACCEPT, DECLINE, END, PING
 * The phone keeps the call (its own mic and speaker); CarPi shows the card and pauses music.
 */
object CallLink {
    private const val TAG = "CarPiCalls"
    /** Must match CarPi Link's LinkService. */
    private val SERVICE_UUID: UUID = UUID.fromString("6c1f3b2e-8a4d-4c55-9b1e-2f0a7c3d5e91")

    enum class State { IDLE, RINGING, DIALING, ACTIVE }

    private val main = Handler(Looper.getMainLooper())
    private val writer = Executors.newSingleThreadExecutor()
    private var app: Context? = null
    private var started = false

    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var out: OutputStream? = null

    // Main thread state
    var phone: String? = null; private set          // model name while connected
    var status = "Starting"; private set
    var state = State.IDLE; private set
    var name = ""; private set
    var number = ""; private set
    var activeSince = 0L; private set               // elapsedRealtime

    private val listeners = mutableSetOf<() -> Unit>()
    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun changed() = listeners.toList().forEach { it() }

    fun start(context: Context) {
        if (started) return
        started = true
        app = context.applicationContext
        Thread(::serverLoop, "CarPiCalls").apply { isDaemon = true; start() }
        main.postDelayed(::ping, 20_000)
    }

    @SuppressLint("MissingPermission")
    private fun serverLoop() {
        val ctx = app ?: return
        if (ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            val ok = Root.run("pm grant ${ctx.packageName} ${Manifest.permission.BLUETOOTH_CONNECT}").ok
            Log.i(TAG, "granted BLUETOOTH_CONNECT with root: $ok")
        }
        while (true) {
            val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter == null || !adapter.isEnabled) {
                setStatus("Bluetooth is off"); sleep(10_000); continue
            }
            try {
                val server = adapter.listenUsingRfcommWithServiceRecord("CarPi Link", SERVICE_UUID)
                setStatus("Waiting for the phone")
                val s = try { server.accept() } finally { try { server.close() } catch (_: Exception) {} }
                Log.i(TAG, "phone connected: ${s.remoteDevice.address}")
                socket = s
                out = s.outputStream
                val reader = s.inputStream.bufferedReader()
                while (true) {
                    val line = reader.readLine() ?: break
                    main.post { handle(line.trim()) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "link: ${e.message}")
                sleep(3_000)
            }
            try { socket?.close() } catch (_: Exception) {}
            socket = null; out = null
            main.post { lost() }
        }
    }

    private fun handle(line: String) {
        val p = line.split('\t')
        when (p[0]) {
            "HELLO" -> { phone = p.getOrNull(1) ?: "Phone"; setStatusNow("Connected to $phone") }
            "RINGING" -> call(State.RINGING, p)
            "DIALING" -> call(State.DIALING, p)
            "ACTIVE" -> {
                val secs = p.getOrNull(3)?.toLongOrNull() ?: 0
                if (state != State.ACTIVE) activeSince = SystemClock.elapsedRealtime() - secs * 1000
                call(State.ACTIVE, p)
            }
            "ENDED" -> ended()
        }
    }

    private fun call(s: State, p: List<String>) {
        name = p.getOrNull(1) ?: ""
        number = p.getOrNull(2) ?: ""
        state = s
        Log.i(TAG, "call ${s.name}")
        val ctx = app ?: return
        focus(ctx, true)
        CallCard.show(ctx)
        changed()
    }

    private fun ended() {
        if (state == State.IDLE) return
        state = State.IDLE
        Log.i(TAG, "call ended")
        val ctx = app ?: return
        CallCard.hide(ctx)
        focus(ctx, false)
        changed()
    }

    /** Link lost: the call carries on on the phone, but CarPi can no longer show it. */
    private fun lost() {
        phone = null
        ended()
        changed()
    }

    // ----- commands (card buttons and steering wheel) -----
    fun accept() { if (state == State.RINGING) send("ACCEPT") }
    fun decline() = when (state) {
        State.RINGING -> send("DECLINE")
        State.DIALING, State.ACTIVE -> send("END")
        State.IDLE -> {}
    }
    fun answerOrEnd() = if (state == State.RINGING) accept() else decline()

    private fun send(line: String) = writer.execute {
        val o = out ?: return@execute
        try { o.write((line + "\n").toByteArray()); o.flush() }
        catch (e: Exception) { try { socket?.close() } catch (_: Exception) {} }
    }

    /** Keeps the link from idling out and notices a phone that went away. */
    private fun ping() {
        send("PING")
        main.postDelayed(::ping, 20_000)
    }

    // ----- audio focus: Poweramp / CarPi Radio pause during a call and resume after -----
    private var focusRequest: AudioFocusRequest? = null

    private fun focus(ctx: Context, on: Boolean) {
        val am = ctx.getSystemService(AudioManager::class.java)
        if (on && focusRequest == null) {
            val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build())
                .build()
            focusRequest = r
            Log.i(TAG, "audio focus: ${am.requestAudioFocus(r)}")
        } else if (!on) {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
            focusRequest = null
        }
    }

    // ----- helpers -----
    private fun setStatus(s: String) = main.post { setStatusNow(s) }
    private fun setStatusNow(s: String) { if (status != s) { status = s; changed() } }
    private fun sleep(ms: Long) = try { Thread.sleep(ms) } catch (_: InterruptedException) {}

    val connected get() = phone != null
}
