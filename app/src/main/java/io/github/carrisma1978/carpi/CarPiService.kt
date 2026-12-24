package io.github.carrisma1978.carpi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import io.github.carrisma1978.carpi.calls.CallLink
import io.github.carrisma1978.carpi.display.Dimmer
import io.github.carrisma1978.carpi.media.VolumeWidget
import io.github.carrisma1978.carpi.monitor.HotWarning
import io.github.carrisma1978.carpi.monitor.HwMonitor
import io.github.carrisma1978.carpi.monitor.HwOverlay
import io.github.carrisma1978.carpi.swc.SwcEngine

/**
 * The always-on "CarPi service". It links Android's brightness slider to the screen's
 * USB backlight and runs the HW monitor, the volume widget, the steering-wheel board, the call link to the
 * phone and the hot CPU warning.
 */
class CarPiService : Service() {
    private val sliderObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = Dimmer.onSliderMoved(this@CarPiService)
    }

    override fun onCreate() {
        super.onCreate()
        startForegroundNotice()
        contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), false, sliderObserver
        )
        // Bring the slider in line with CarPi's current level.
        Dimmer.apply(this)
        HwMonitor.start(this)
        HwOverlay.sync(this)
        VolumeWidget.start(this)
        SwcEngine.start(this)
        CallLink.start(this)
        // The hot warning and the fan icon are notifications: Android 13+ needs this permission
        // (never asked for, so they were silently dropped). Granted with root, like the others.
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            Thread { Root.run("pm grant $packageName android.permission.POST_NOTIFICATIONS") }.start()
        HotWarning.start(this)
        io.github.carrisma1978.carpi.monitor.FanIcon.start(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        HwOverlay.hide(this)
        HwMonitor.stop()
        VolumeWidget.stop(this)
        HotWarning.stop()
        io.github.carrisma1978.carpi.monitor.FanIcon.stop(this)
        contentResolver.unregisterContentObserver(sliderObserver)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundNotice() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "CarPi service", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Keeps CarPi's background features running"
                setShowBadge(false)
            }
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_dim)
            .setContentTitle("CarPi is running")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID, n)
        }
    }

    companion object {
        private const val CHANNEL = "carpi_service"
        private const val ID = 1

        fun start(context: Context) {
            context.startForegroundService(Intent(context, CarPiService::class.java))
        }
    }
}
