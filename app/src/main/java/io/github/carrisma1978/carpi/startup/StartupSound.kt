package io.github.carrisma1978.carpi.startup

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.Root
import kotlin.concurrent.thread

/**
 * The start-up sound: played once after boot, when the amp is on (the CarPiHAT script
 * switches OUT0, the amp remote, once Android has booted and the ignition is on).
 * Played as media through the DAC+, at its own volume; the media volume is put back after.
 */
object StartupSound {
    private const val TAG = "CarPiStartup"
    private const val OUT0 = "/sys/class/gpio/gpio539/value"
    /** Longest wait for the amp before playing anyway. */
    private const val AMP_WAIT_MS = 60_000L

    data class Sound(val group: String, val title: String, val uri: String)

    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var savedVolume = -1
    private var focus: AudioFocusRequest? = null
    @Volatile var lastPlayed = ""; private set
    /** What happened to the start-up sound (shown in the panel: the log is overwritten quickly). */
    @Volatile var lastResult = ""; private set
    private var reporting = false   // the sound now playing is the start-up one

    /** All of Android's notification, alarm and ringtone sounds, grouped by type. */
    fun systemSounds(ctx: Context): List<Sound> {
        val out = mutableListOf<Sound>()
        for ((type, group) in listOf(
            RingtoneManager.TYPE_NOTIFICATION to "Notification",
            RingtoneManager.TYPE_ALARM to "Alarm",
            RingtoneManager.TYPE_RINGTONE to "Ringtone",
        )) {
            try {
                val rm = RingtoneManager(ctx).apply { setType(type) }
                val c = rm.cursor
                val seen = mutableSetOf<String>()
                while (c.moveToNext()) {
                    val uri = rm.getRingtoneUri(c.position).toString()
                    if (seen.add(uri)) out += Sound(group, c.getString(RingtoneManager.TITLE_COLUMN_INDEX), uri)
                }
            } catch (e: Exception) {
                Log.w(TAG, "no $group sounds: ${e.message}")
            }
        }
        return out
    }

    /** Plays [uri] now at [volume] % (preview, or at boot). */
    fun play(context: Context, uri: String, volume: Int, atBoot: Boolean = false) = main.post {
        val ctx = context.applicationContext
        stopNow(ctx)
        reporting = atBoot
        if (uri.isEmpty()) return@post
        val am = ctx.getSystemService(AudioManager::class.java)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        try {
            val mp = MediaPlayer()
            mp.setAudioAttributes(attrs)
            mp.setDataSource(ctx, Uri.parse(uri))
            mp.setOnCompletionListener { result("played to the end"); reporting = false; stopNow(ctx) }
            mp.setOnErrorListener { _, what, extra ->
                Log.w(TAG, "play error $what/$extra"); result("player error $what/$extra"); reporting = false; stopNow(ctx); true
            }
            mp.prepare()
            // Its own volume: set the media volume for the sound, put it back afterwards.
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            savedVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            am.setStreamVolume(AudioManager.STREAM_MUSIC,
                (max * volume.coerceIn(0, 100) + 50) / 100, 0)
            focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs).build()
            val granted = am.requestAudioFocus(focus!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            mp.start()
            player = mp
            result("started: ${mp.duration} ms long, media volume ${am.getStreamVolume(AudioManager.STREAM_MUSIC)}/$max" +
                if (granted) "" else ", audio focus refused")
        } catch (e: Exception) {
            Log.w(TAG, "could not play $uri: ${e.message}")
            result("could not play: ${e.message}")
            stopNow(ctx)
        }
    }

    fun stop(context: Context) = main.post { stopNow(context.applicationContext) }

    val isPlaying get() = player != null

    /** Records a step of the start-up sound (only while it is the one playing). */
    private fun result(s: String) {
        if (!reporting) return
        lastResult = if (lastResult.isEmpty()) s else "$lastResult; $s"
        Log.i(TAG, s)
    }

    private fun stopNow(ctx: Context) {
        if (player != null && reporting) result("stopped before the end")
        reporting = false
        val mp = player
        player = null
        try { mp?.stop() } catch (_: Exception) {}
        try { mp?.release() } catch (_: Exception) {}
        val am = ctx.getSystemService(AudioManager::class.java)
        if (savedVolume >= 0) { am.setStreamVolume(AudioManager.STREAM_MUSIC, savedVolume, 0); savedVolume = -1 }
        focus?.let { am.abandonAudioFocusRequest(it) }
        focus = null
    }

    /** At boot: wait for the amp, then play the chosen sound once. */
    fun onBoot(context: Context) {
        val ctx = context.applicationContext
        val prefs = Prefs(ctx)
        if (!prefs.startupOn || prefs.startupUri.isEmpty()) return
        thread(name = "CarPiStartup") {
            val start = SystemClock.elapsedRealtime()
            var ampOn = false
            while (SystemClock.elapsedRealtime() - start < AMP_WAIT_MS) {
                if (Root.run("cat $OUT0").out.trim() == "1") { ampOn = true; break }
                Thread.sleep(500)
            }
            val waited = (SystemClock.elapsedRealtime() - start) / 1000
            Log.i(TAG, if (ampOn) "amp on after ${waited}s" else "amp not on after ${waited}s, playing anyway")
            Thread.sleep(prefs.startupDelay.coerceIn(0, 10) * 1000L)
            lastPlayed = java.text.SimpleDateFormat("d MMM HH:mm:ss", java.util.Locale.UK).format(java.util.Date()) +
                if (ampOn) " (amp was on)" else " (amp not on)"
            Log.i(TAG, "playing ${prefs.startupName}")
            lastResult = ""
            play(ctx, prefs.startupUri, prefs.startupVolume, atBoot = true)
        }
    }
}
