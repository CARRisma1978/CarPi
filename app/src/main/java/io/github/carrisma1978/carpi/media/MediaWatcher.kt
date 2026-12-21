package io.github.carrisma1978.carpi.media

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.IntentFilter
import android.net.Uri
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.carrisma1978.carpi.Prefs
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/** One track from a player's media session. */
data class Track(val pkg: String, val title: String, val artist: String, val album: String,
                 val art: Bitmap?, val artUri: String? = null) {
    val key get() = "$pkg|$title|$artist"
}

/**
 * Watches every player's media session (any app: Poweramp, YouTube Music, Spotify...).
 * On a track change it shows the popup, unless the player is the app in front.
 */
object MediaWatcher {
    private const val TAG = "CarPiMedia"

    /** Players left out entirely: no popup, no "Now playing", not in the panel's player list. */
    val IGNORED = setOf("io.github.carrisma1978.carpiradio")

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var app: Context? = null
    private var msm: MediaSessionManager? = null
    private val watched = mutableMapOf<MediaSession.Token, Pair<MediaController, MediaController.Callback>>()
    private val lastKey = mutableMapOf<String, String>()
    private val listeners = CopyOnWriteArraySet<(Track?) -> Unit>()

    /** The most recent track of the playing (or last played) player. */
    @Volatile var nowPlaying: Track? = null
        private set

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { onSessions(it) }

    fun start(context: Context) = main.post {
        if (msm != null) return@post
        val ctx = context.applicationContext
        app = ctx
        val m = ctx.getSystemService(MediaSessionManager::class.java)
        try {
            val comp = MediaListener.component(ctx)
            m.addOnActiveSessionsChangedListener(sessionsListener, comp, main)
            msm = m
            onSessions(m.getActiveSessions(comp))
            Log.i(TAG, "watching media sessions")
        } catch (e: SecurityException) {
            Log.w(TAG, "no notification access", e)
        }
    }

    fun stop() = main.post {
        msm?.removeOnActiveSessionsChangedListener(sessionsListener)
        msm = null
        watched.values.forEach { (c, cb) -> c.unregisterCallback(cb) }
        watched.clear()
    }

    fun addListener(l: (Track?) -> Unit) { listeners += l; main.post { l(nowPlaying) } }
    fun removeListener(l: (Track?) -> Unit) { listeners -= l }

    private fun onSessions(list: List<MediaController>?) {
        val now = list.orEmpty()
        val tokens = now.map { it.sessionToken }.toSet()
        watched.keys.filter { it !in tokens }.forEach { t ->
            watched.remove(t)?.let { (c, cb) -> c.unregisterCallback(cb) }
        }
        now.filter { it.sessionToken !in watched }.forEach { c ->
            val cb = object : MediaController.Callback() {
                override fun onMetadataChanged(md: MediaMetadata?) = onTrack(c, md, announce = true)
            }
            c.registerCallback(cb, main)
            watched[c.sessionToken] = c to cb
            onTrack(c, c.metadata, announce = false)   // already playing: remember it, no popup
        }
    }

    private fun onTrack(c: MediaController, md: MediaMetadata?, announce: Boolean) {
        val ctx = app ?: return
        md ?: return
        // CarPi Radio shows its own station and programme info: no popup and no "Now playing"
        // for it (user request).
        if (c.packageName in IGNORED) return
        val title = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md.description.title?.toString() ?: return
        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: md.description.subtitle?.toString() ?: ""
        val album = md.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        // Players put the art in different places: a bitmap, or a link (URI) to load.
        val art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            ?: md.description.iconBitmap
        val artUri = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            ?: md.getString(MediaMetadata.METADATA_KEY_ART_URI)
            ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
            ?: md.description.iconUri?.toString()
        val track = Track(c.packageName, title, artist, album, art, artUri)

        val prefs = Prefs(ctx)
        if (c.packageName !in prefs.seenPlayers) prefs.seenPlayers = prefs.seenPlayers + c.packageName

        if (lastKey[c.packageName] == track.key) {
            // Same track again, often with the album art arriving a moment later.
            if (art != null || artUri != null) worker.execute { TrackPopup.updateArt(withArt(ctx, track)) }
            if (nowPlaying?.key == track.key) nowPlaying = track
            return
        }
        lastKey[c.packageName] = track.key

        val state = c.playbackState?.state
        val stopped = state == null || state == PlaybackState.STATE_NONE ||
            state == PlaybackState.STATE_STOPPED || state == PlaybackState.STATE_ERROR
        if (!stopped || nowPlaying == null) {
            nowPlaying = track
            listeners.forEach { it(track) }
        }
        if (!announce || stopped || !prefs.popupOn) return
        if (prefs.popupPlayer.isNotEmpty() && prefs.popupPlayer != c.packageName) return

        worker.execute {
            val front = foregroundApp(ctx)
            if (front == c.packageName) {
                Log.i(TAG, "track change, ${c.packageName} is in front: no popup")
                return@execute
            }
            val t = withArt(ctx, track)
            main.post { TrackPopup.show(ctx, t) }
        }
    }

    /** Loads the art from its URI if the player gave a link instead of a bitmap. Worker thread. */
    fun withArt(context: Context, t: Track): Track {
        if (t.art != null) return t
        if (t.artUri.isNullOrEmpty()) {
            return if (t.pkg == POWERAMP) t.copy(art = powerampArt(context, t)) else t
        }
        return try {
            val uri = Uri.parse(t.artUri)
            val cr = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 256 && bounds.outHeight / (sample * 2) >= 256) sample *= 2
            val bmp = cr.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }
            if (bmp == null) Log.w(TAG, "art not readable: ${t.artUri}")
            t.copy(art = bmp)
        } catch (e: Exception) {
            Log.w(TAG, "art load failed: ${t.artUri}: ${e.message}")
            t
        }
    }

    private const val POWERAMP = "com.maxmpz.audioplayer"

    /** Decodes image bytes, scaled down to about 256 px. */
    private fun decodeSmall(bytes: ByteArray?): Bitmap? {
        if (bytes == null || bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 256 && bounds.outHeight / (sample * 2) >= 256) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /**
     * Poweramp doesn't put art in its media session. Its API does: the sticky TRACK_CHANGED
     * broadcast gives the track's realId, and content://com.maxmpz.audioplayer.aa/files/<realId>
     * gives the picture (the one embedded in the file, or Poweramp's cached copy).
     * Waits up to ~2 s for the broadcast to catch up with the media session. Worker thread.
     */
    private fun powerampArt(context: Context, t: Track): Bitmap? {
        repeat(8) { attempt ->
            val filter = IntentFilter("com.maxmpz.audioplayer.TRACK_CHANGED")
            val sticky = if (android.os.Build.VERSION.SDK_INT >= 33)
                context.registerReceiver(null, filter, Context.RECEIVER_EXPORTED)
            else context.registerReceiver(null, filter)
            val track = sticky?.getBundleExtra("track")
            if (track != null && track.getString("title") == t.title) {
                val realId = track.getLong("realId", -1L)
                if (realId < 0) return null
                val uri = Uri.parse("content://com.maxmpz.audioplayer.aa/files/$realId")
                return try {
                    // The descriptor may be a pipe (read once only), so take the bytes first.
                    val bytes = context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        java.io.FileInputStream(pfd.fileDescriptor).readBytes()
                    }
                    decodeSmall(bytes).also {
                        Log.i(TAG, "Poweramp art for realId $realId: ${bytes?.size ?: 0} bytes, picture ${it != null}")
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Poweramp art failed: ${e.message}")
                    null
                }
            }
            if (attempt == 0) Log.i(TAG, "Poweramp track broadcast: ${track?.getString("title")}")
            Thread.sleep(250)
        }
        return null
    }

    /** Package of the app in front, from usage events (usage access granted with root). */
    fun foregroundApp(context: Context): String? {
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val end = System.currentTimeMillis()
        val events = try { usm.queryEvents(end - 6 * 3600_000L, end) } catch (_: Exception) { return null }
        val e = UsageEvents.Event()
        var front: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) front = e.packageName
        }
        return front
    }
}
