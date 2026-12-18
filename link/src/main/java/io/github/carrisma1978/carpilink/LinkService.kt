package io.github.carrisma1978.carpilink

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.io.OutputStream
import java.util.UUID

/**
 * Keeps the Bluetooth link to CarPi (the car paired as a companion device). The phone
 * connects to CarPi's RFCOMM service and retries while the car is out of range.
 * Lines, tab separated, end with \n:
 *   phone → car: HELLO name, RINGING name number, DIALING name number,
 *                ACTIVE name number seconds, ENDED, PONG
 *   car → phone: ACCEPT, DECLINE, END, PING
 */
class LinkService : Service() {
    @Volatile private var running = false
    private var thread: Thread? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotice("Waiting for the car")
        running = true
        thread = Thread(::loop, "CarPiLink").apply { start() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        running = false
        closeSocket()
        thread?.interrupt()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Bluetooth address of the car paired as a companion device, or null. */
    private fun carAddress(): String? {
        val cdm = getSystemService(CompanionDeviceManager::class.java)
        return try {
            if (Build.VERSION.SDK_INT >= 33)
                cdm.myAssociations.firstNotNullOfOrNull { it.deviceMacAddress?.toString()?.uppercase() }
            else @Suppress("DEPRECATION") cdm.associations.firstOrNull()?.uppercase()
        } catch (e: Exception) { null }
    }

    @SuppressLint("MissingPermission")
    private fun loop() {
        var waitLogged = false
        while (running) {
            val mac = carAddress()
            val adapter = getSystemService(BluetoothManager::class.java)?.adapter
            if (mac == null || adapter == null || !adapter.isEnabled) {
                setStatus(false, if (mac == null) "Not paired with the car" else "Bluetooth is off")
                sleep(15_000); continue
            }
            try {
                val s = adapter.getRemoteDevice(mac).createRfcommSocketToServiceRecord(SERVICE_UUID)
                s.connect()
                socket = s
                out = s.outputStream
                waitLogged = false
                carName = try { s.remoteDevice.name } catch (e: SecurityException) { null } ?: "the car"
                setStatus(true, "Connected to $carName")
                CallControl.log("Connected to $carName")
                write("HELLO\t${Build.MODEL}")
                CallControl.currentLine()?.let { write(it) }
                val reader = s.inputStream.bufferedReader()
                while (running) {
                    val line = reader.readLine() ?: break
                    handle(line.trim())
                }
                CallControl.log("Link to the car closed")
            } catch (e: Exception) {
                if (!waitLogged && running) { CallControl.log("Car not reachable, retrying (${e.message})"); waitLogged = true }
            }
            closeSocket()
            setStatus(false, "Waiting for the car")
            sleep(10_000)
        }
    }

    private fun handle(line: String) {
        when (line.substringBefore('\t')) {
            "PING" -> write("PONG")
            "ACCEPT" -> main.post { CallControl.log("Car: Accept"); CallControl.accept(this) }
            "DECLINE", "END" -> main.post { CallControl.log("Car: ${line.lowercase()}"); CallControl.decline(this) }
        }
    }

    private fun sleep(ms: Long) = try { Thread.sleep(ms) } catch (_: InterruptedException) {}

    private fun closeSocket() {
        try { socket?.close() } catch (_: Exception) {}
        socket = null; out = null
    }

    private fun setStatus(isConnected: Boolean, text: String) {
        if (connected == isConnected && status == text) return
        connected = isConnected; status = text
        startForegroundNotice(text)
        CallControl.changed()
    }

    private fun startForegroundNotice(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Link to the car", NotificationManager.IMPORTANCE_MIN).apply {
                setShowBadge(false)
            })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("CarPi Link")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        try {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: Exception) {
            CallControl.log("Could not keep running: ${e.message}")
        }
    }

    companion object {
        /** Must match CarPi's CallLink. */
        val SERVICE_UUID: UUID = UUID.fromString("6c1f3b2e-8a4d-4c55-9b1e-2f0a7c3d5e91")
        private const val CHANNEL = "link"
        private val main = Handler(Looper.getMainLooper())

        @Volatile private var socket: BluetoothSocket? = null
        @Volatile private var out: OutputStream? = null
        @Volatile var connected = false; private set
        @Volatile var status = "Not started"; private set
        @Volatile var carName = "the car"; private set
        private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()

        fun start(ctx: Context) {
            try { ctx.startForegroundService(Intent(ctx, LinkService::class.java)) }
            catch (e: Exception) { CallControl.log("Could not start the link: ${e.message}") }
        }

        /** Sends one line to the car, if connected. */
        fun send(line: String) = writer.execute { write(line) }

        private fun write(line: String) {
            val o = out ?: return
            try { o.write((line + "\n").toByteArray()); o.flush() }
            catch (e: Exception) { try { socket?.close() } catch (_: Exception) {} }
        }
    }
}

/** Starts the link after the phone boots or CarPi Link is updated. */
class BootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) = LinkService.start(ctx)
}
