package io.github.carrisma1978.carpi.startup

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The spoken start-up message, read out by Android's text-to-speech (Speech Services by
 * Google). Played as media through the DAC+ at the start-up volume; the media volume is put
 * back after. Speed and pitch are Android's own (Settings → Text-to-speech).
 */
object StartupSpeech {
    private const val TAG = "CarPiSpeech"
    private const val UTTERANCE = "carpi_startup"

    class VoiceItem(val name: String, val label: String)

    private var tts: TextToSpeech? = null
    @Volatile private var ready = false

    /** Starts Speech Services early at boot (it takes ~15 s) and loads the voice, so the message needn't wait. */
    fun warmUp(ctx: Context, voiceName: String): Boolean {
        val t = engine(ctx, 45_000) ?: return false
        // The first message after boot also waits while the voice loads (~14 s seen):
        // make a short practice one into a file (not played) so the voice is loaded.
        useVoice(t, voiceName)
        val done = CountDownLatch(1)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { done.countDown() }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { done.countDown() }
        })
        val f = java.io.File(ctx.cacheDir, "speech_warmup.wav")
        if (t.synthesizeToFile("Systems online", Bundle(), f, "carpi_warmup") == TextToSpeech.SUCCESS)
            done.await(40, TimeUnit.SECONDS)
        f.delete()
        return true
    }

    private fun useVoice(t: TextToSpeech, voiceName: String) {
        if (voiceName.isNotEmpty()) {
            t.voices?.firstOrNull { it.name == voiceName }?.let { t.voice = it }
        } else t.language = Locale.UK
    }

    @Synchronized
    private fun engine(ctx: Context, timeoutMs: Long): TextToSpeech? {
        tts?.let { if (ready) return it }
        val latch = CountDownLatch(1)
        var ok = false
        val t = TextToSpeech(ctx.applicationContext) { status ->
            ok = status == TextToSpeech.SUCCESS; latch.countDown()
        }
        latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        if (!ok) { Log.w(TAG, "speech engine not ready"); try { t.shutdown() } catch (_: Exception) {}; return null }
        tts = t; ready = true
        return t
    }

    /**
     * English (UK) voices, in a fixed order, labelled "Voice 1…" with whether they work
     * offline. Call off the main thread.
     */
    fun voices(ctx: Context): List<VoiceItem> {
        val t = engine(ctx, 15_000) ?: return emptyList()
        val list = try { t.voices?.toList().orEmpty() } catch (_: Exception) { emptyList() }
        return list.filter { it.locale.language == "en" && it.locale.country == "GB" }
            .sortedWith(compareBy({ it.isNetworkConnectionRequired }, { it.name }))
            .mapIndexed { i, v -> VoiceItem(v.name, "Voice ${i + 1} · ${where(v)}") }
    }

    private fun where(v: Voice): String = when {
        "notInstalled" in v.features -> "not downloaded"
        v.isNetworkConnectionRequired -> "needs internet"
        else -> "works offline"
    }

    /** Label for a saved voice name ("" = Android's default). */
    fun label(ctx: Context, name: String): String {
        if (name.isEmpty()) return "Android's Default Voice"
        return voices(ctx).firstOrNull { it.name == name }?.label ?: name
    }

    /** "Good morning" etc. for [hour] (0–23). */
    fun greeting(hour: Int) = when (hour) {
        in 5..11 -> "Good morning"
        in 12..17 -> "Good afternoon"
        else -> "Good evening"
    }

    /**
     * True if the clock looks right: the RTC has no battery, so until network time arrives the
     * clock is far in the past (earlier than when CarPi was installed or updated).
     */
    fun clockSet(ctx: Context): Boolean = try {
        val installed = ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime
        System.currentTimeMillis() >= installed
    } catch (_: Exception) { false }

    /** The words to say: the greeting (if on and the clock is right), then the message. */
    fun text(ctx: Context, message: String, greeting: Boolean): String {
        val g = if (greeting && clockSet(ctx)) greeting(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) else null
        return listOfNotNull(g, message.trim().ifEmpty { null }).joinToString(". ")
    }

    /**
     * Speaks [text] with [voiceName] at [volume] % and waits until it has finished.
     * Returns null when spoken, or what went wrong. Call off the main thread.
     */
    fun speak(ctx: Context, text: String, voiceName: String, volume: Int): String? = synchronized(lock) {
        if (text.isBlank()) return "no message"
        val t = engine(ctx, 30_000) ?: return "speech engine not ready"
        val am = ctx.getSystemService(AudioManager::class.java)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        t.setAudioAttributes(attrs)
        useVoice(t, voiceName)
        val done = CountDownLatch(1)
        var error: String? = null
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { done.countDown() }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { error = "speech error"; done.countDown() }
            override fun onError(id: String?, code: Int) { error = "speech error $code"; done.countDown() }
        })
        // Its own volume, as the start-up sound: set the media volume, put it back afterwards.
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val saved = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, (max * volume.coerceIn(0, 100) + 50) / 100, 0)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs).build()
        am.requestAudioFocus(focus)
        try {
            val r = t.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), UTTERANCE)
            if (r != TextToSpeech.SUCCESS) error = "could not start speaking"
            else if (!done.await(60, TimeUnit.SECONDS)) error = "speech did not finish"
        } finally {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, saved, 0)
            am.abandonAudioFocusRequest(focus)
        }
        Log.i(TAG, error ?: "spoke: $text")
        error
    }

    // ----- recorded message -----
    // At boot Speech Services takes ~30 s to start and load a voice, which held up the
    // start-up sound. So the message is recorded to files whenever it changes (plain, and with
    // each greeting), and at boot the right file is simply played, like the sound.

    private val GREETINGS = listOf("morning", "afternoon", "evening")
    private val lock = Any()

    private fun dir(ctx: Context) = java.io.File(ctx.filesDir, "speech")
    private fun stamp(message: String, voice: String) = "$voice\n${message.trim()}"

    /** True if the recorded files match [message] and [voice]. */
    fun recorded(ctx: Context, message: String, voice: String): Boolean = try {
        java.io.File(dir(ctx), "stamp.txt").readText() == stamp(message, voice)
    } catch (_: Exception) { false }

    /** The recorded file to play: with the greeting for [hour], or plain (hour = null). */
    fun recordedFile(ctx: Context, hour: Int?): java.io.File? {
        val name = if (hour == null) "plain" else greeting(hour).substringAfter("Good ")
        return java.io.File(dir(ctx), "$name.wav").takeIf { it.length() > 0 }
    }

    /**
     * Records [message] in [voice] (plain and with each greeting), unless already done.
     * Returns null when recorded, or what went wrong. Call off the main thread.
     */
    fun record(ctx: Context, message: String, voice: String): String? = synchronized(lock) {
        if (recorded(ctx, message, voice)) return null
        val t = engine(ctx, 45_000) ?: return "speech engine not ready"
        useVoice(t, voice)
        val d = dir(ctx).apply { mkdirs() }
        java.io.File(d, "stamp.txt").delete()
        d.listFiles()?.forEach { it.delete() }
        val msg = message.trim()
        val texts = mutableMapOf<String, String>()
        if (msg.isNotEmpty()) texts["plain"] = msg
        for (g in GREETINGS) texts[g] = listOfNotNull("Good $g", msg.ifEmpty { null }).joinToString(". ")
        for ((name, text) in texts) {
            val done = CountDownLatch(1)
            var ok = true
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { done.countDown() }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { ok = false; done.countDown() }
            })
            val tmp = java.io.File(d, "$name.tmp")
            if (t.synthesizeToFile(text, Bundle(), tmp, "carpi_rec_$name") != TextToSpeech.SUCCESS ||
                !done.await(60, TimeUnit.SECONDS) || !ok || tmp.length() == 0L) {
                tmp.delete(); return "could not record \"$text\""
            }
            tmp.renameTo(java.io.File(d, "$name.wav"))
        }
        java.io.File(d, "stamp.txt").writeText(stamp(message, voice))
        Log.i(TAG, "recorded the message (${texts.size} files)")
        null
    }

    /** Stops a message being spoken (leaving the page). */
    fun stop() { try { tts?.stop() } catch (_: Exception) {} }
}
