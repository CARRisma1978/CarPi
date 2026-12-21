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

    /** Android's notification sounds (alarms and ringtones were dropped from the list, user request 19 Dec). */
    fun systemSounds(ctx: Context): List<Sound> {
        val out = mutableListOf<Sound>()
        for ((type, group) in listOf(
            RingtoneManager.TYPE_NOTIFICATION to "Notification",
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
            mp.setOnCompletionListener {
                if (reporting) bootDone?.countDown()
                result("played to the end"); reporting = false; stopNow(ctx)
            }
            mp.setOnErrorListener { _, what, extra ->
                if (reporting) bootDone?.countDown()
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

    /** Counted down when the start-up sound stops (so the message can follow it). */
    @Volatile private var bootDone: java.util.concurrent.CountDownLatch? = null

    private fun stopNow(ctx: Context) {
        if (player != null && reporting) result("stopped before the end")
        if (reporting) bootDone?.countDown()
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

    /** Plays [uri] at start-up and waits until it has finished (up to 2 minutes). */
    private fun playAtBootAndWait(ctx: Context, uri: String, volume: Int) {
        val latch = java.util.concurrent.CountDownLatch(1)
        bootDone = latch
        play(ctx, uri, volume, atBoot = true)
        latch.await(120, java.util.concurrent.TimeUnit.SECONDS)
        bootDone = null
    }

    /** At boot: wait for the amp, then play the sound and/or say the message, in the chosen order. */
    fun onBoot(context: Context) {
        val ctx = context.applicationContext
        val prefs = Prefs(ctx)
        val order = when (prefs.startupMode) {
            "sound" -> listOf("sound")
            "message" -> listOf("message")
            "sound_message" -> listOf("sound", "message")
            "message_sound" -> listOf("message", "sound")
            else -> return
        }.filter { it != "sound" || prefs.startupUri.isNotEmpty() }
        if (order.isEmpty()) return
        // The message is normally a recorded file (no wait). If not recorded yet (e.g. after an
        // import), it is spoken live: Speech Services takes ~30 s to start and load a voice at
        // boot, so start it now, during the amp wait.
        val recorded = StartupSpeech.recorded(ctx, prefs.startupMessage, prefs.startupVoice)
        val warm = if ("message" in order && !recorded) thread(name = "CarPiSpeechWarm") {
            Log.i(TAG, "speech engine " + if (StartupSpeech.warmUp(ctx, prefs.startupVoice)) "ready" else "not ready")
        } else null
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
            lastResult = ""
            // Speaking live: both play only once the speech engine is ready, so they follow closely.
            if (warm != null) {
                warm.join(90_000)
                reporting = true
                result("speech ready ${(SystemClock.elapsedRealtime() - start) / 1000} s after CarPi started")
                reporting = false
            }
            for (item in order) {
                if (item == "sound") {
                    Log.i(TAG, "playing ${prefs.startupName}")
                    playAtBootAndWait(ctx, prefs.startupUri, prefs.startupVolume)
                } else {
                    // The greeting needs the right time: the RTC has no battery, so wait a little
                    // for network time (counted from CarPi's start); if it doesn't come, it is left out.
                    if (prefs.startupGreeting) {
                        while (!StartupSpeech.clockSet(ctx) && SystemClock.elapsedRealtime() - start < CLOCK_WAIT_MS)
                            Thread.sleep(500)
                    }
                    val clockOk = StartupSpeech.clockSet(ctx)
                    val hour = if (prefs.startupGreeting && clockOk)
                        java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) else null
                    val file = if (recorded) StartupSpeech.recordedFile(ctx, hour) else null
                    val note = if (prefs.startupGreeting && !clockOk) " (greeting left out: clock not set yet)" else ""
                    if (file != null) {
                        reporting = true; result("message from its recording$note"); reporting = false
                        playAtBootAndWait(ctx, android.net.Uri.fromFile(file).toString(), prefs.startupVolume)
                    } else {
                        val text = StartupSpeech.text(ctx, prefs.startupMessage, prefs.startupGreeting)
                        val err = StartupSpeech.speak(ctx, text, prefs.startupVoice, prefs.startupVolume)
                        reporting = true
                        result(err?.let { "message: $it" } ?: "message spoken live$note")
                        reporting = false
                        // Record it now, so the next start-up has no wait.
                        StartupSpeech.record(ctx, prefs.startupMessage, prefs.startupVoice)
                    }
                }
            }
        }
    }

    /** Longest wait (from CarPi's start) for network time before the greeting is left out. */
    private const val CLOCK_WAIT_MS = 25_000L
}
