package io.github.carrisma1978.carpi.media

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.media.AudioManager
import android.widget.RemoteViews
import io.github.carrisma1978.carpi.CarPiService
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.R
import kotlin.math.roundToInt

/**
 * Home-screen media volume widget: six layouts with blocks to tap and four one-cell icons, all chosen
 * in Android's widget picker. Android widgets can't hold a draggable slider, so a tap on a block sets
 * that level, and an icon opens [VolumeSlider]. They follow every volume change (steering wheel,
 * phone, Android's slider) through the CarPi service. The volume is shown as Android's own steps, 0–25.
 */
open class VolumeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        CarPiService.start(context)
        update(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) { super.onReceive(context, intent); return }
        when (val what = intent.getIntExtra(EXTRA, NOTHING)) {
            MUTE -> toggleMute(context)
            DOWN -> setLevel(context, state(context).level - 1)
            UP -> setLevel(context, state(context).level + 1)
            OPEN -> VolumeSlider.show(context)
            in 1..100 -> setLevel(context, what)
        }
    }

    companion object {
        private const val ACTION = "io.github.carrisma1978.carpi.action.VOLUME_WIDGET"
        private const val EXTRA = "what"   // 1–100 = that step, or one of these
        private const val NOTHING = 0
        private const val MUTE = 101
        private const val DOWN = 102
        private const val UP = 103
        private const val OPEN = 104
        private const val STREAM = AudioManager.STREAM_MUSIC

        private val BLOCKS = intArrayOf(
            R.id.vol_b1, R.id.vol_b2, R.id.vol_b3, R.id.vol_b4, R.id.vol_b5,
            R.id.vol_b6, R.id.vol_b7, R.id.vol_b8, R.id.vol_b9, R.id.vol_b10,
            R.id.vol_b11, R.id.vol_b12,
        )
        private val COLUMNS = intArrayOf(
            R.id.vol_c1, R.id.vol_c2, R.id.vol_c3, R.id.vol_c4, R.id.vol_c5,
            R.id.vol_c6, R.id.vol_c7, R.id.vol_c8, R.id.vol_c9, R.id.vol_c10,
            R.id.vol_c11, R.id.vol_c12,
        )

        /** One entry in Android's widget picker. All block layouts use the same view ids. */
        class Look(val provider: Class<out VolumeWidget>, val layout: Int, val blocks: Int = 12,
                   val icon: VolumeArt.Icon? = null)

        private val TWO_ROWS = Look(VolumeWidget::class.java, R.layout.volume_widget)
        private val RISING = Look(VolumeWidgetRising::class.java, R.layout.volume_rising)
        private val LOOKS = listOf(
            TWO_ROWS, RISING,
            Look(VolumeWidgetRow::class.java, R.layout.volume_row),
            Look(VolumeWidgetVertical10::class.java, R.layout.volume_vertical_10),
            Look(VolumeWidgetVertical5::class.java, R.layout.volume_vertical_5, 5),
            Look(VolumeWidgetVerticalPlain::class.java, R.layout.volume_vertical_plain),
            Look(VolumeIconSpeaker::class.java, R.layout.volume_icon, 0, VolumeArt.Icon.SPEAKER),
            Look(VolumeIconRing::class.java, R.layout.volume_icon, 0, VolumeArt.Icon.RING),
            Look(VolumeIconTile::class.java, R.layout.volume_icon, 0, VolumeArt.Icon.TILE),
            Look(VolumeIconNumber::class.java, R.layout.volume_icon, 0, VolumeArt.Icon.NUMBER),
        )

        /** The level, or while muted (when Android reports 0) the one before it. */
        private var level = 0
        private var muted = false

        /** The Media Player page's preview, while it is on screen. */
        var onChange: (() -> Unit)? = null

        private val watcher = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = update(context)
        }

        /** Called by the CarPi service. */
        fun start(context: Context) {
            // Starts out looking like the HW monitor; its own settings from then on.
            Prefs(context).initVolumeLook()
            context.registerReceiver(watcher, IntentFilter().apply {
                addAction("android.media.VOLUME_CHANGED_ACTION")
                addAction("android.media.STREAM_MUTE_CHANGED_ACTION")
                addAction("android.media.STREAM_DEVICES_CHANGED_ACTION")
            })
            update(context)
        }

        fun stop(context: Context) {
            try { context.unregisterReceiver(watcher) } catch (_: IllegalArgumentException) {}
        }

        fun update(context: Context) {
            val awm = AppWidgetManager.getInstance(context)
            for (look in LOOKS) {
                val ids = awm.getAppWidgetIds(ComponentName(context, look.provider))
                if (ids.isNotEmpty()) awm.updateAppWidget(ids, views(context, look))
            }
            VolumeSlider.refresh()
            onChange?.invoke()
        }

        fun views(context: Context, look: Look = TWO_ROWS): RemoteViews {
            val am = context.getSystemService(AudioManager::class.java)
            val prefs = Prefs(context)
            read(am)
            val max = am.getStreamMaxVolume(STREAM)
            val silent = muted && level > 0
            if (look.icon != null) return RemoteViews(context.packageName, look.layout).apply {
                setImageViewBitmap(R.id.vol_icon,
                    VolumeArt.icon(look.icon, level, max, silent, prefs.volBarColor, prefs.volOpacity))
                setContentDescription(R.id.vol_icon, if (silent) "Volume, muted" else "Volume $level")
                setOnClickPendingIntent(R.id.vol_root, tap(context, OPEN))
            }
            val steps = max / look.blocks   // per block: 2 with twelve blocks, 5 with five
            val lit = if (look.blocks == 12) level / steps
                      else if (level == 0) 0 else (level / steps.toFloat()).roundToInt().coerceAtLeast(1)
            // Twelve blocks: an odd step shows as the next block at half brightness.
            val half = if (look.blocks == 12 && level % steps != 0) lit else -1
            val color = if (silent) VolumeArt.MUTED else prefs.volBarColor
            return RemoteViews(
                context.packageName, look.layout
            ).apply {
                setInt(R.id.vol_bg, "setImageAlpha", prefs.volOpacity.coerceIn(0, 100) * 255 / 100)
                setTextViewText(R.id.vol_text, if (silent) "Muted" else "$level")
                setImageViewResource(R.id.vol_mute, if (silent || level == 0) R.drawable.ic_vol_off else R.drawable.ic_vol_on)
                setContentDescription(R.id.vol_mute, if (silent) "Unmute" else "Mute")
                BLOCKS.take(look.blocks).forEachIndexed { i, id ->
                    setInt(id, "setColorFilter", if (i < lit) color else if (i == half) mix(color, VolumeArt.OFF) else VolumeArt.OFF)
                    setOnClickPendingIntent(if (look == RISING) COLUMNS[i] else id, tap(context, (i + 1) * steps))
                }
                // Android opens the app for a tap that hits no button, so the rest does nothing.
                setOnClickPendingIntent(R.id.vol_root, tap(context, NOTHING))
                setOnClickPendingIntent(R.id.vol_mute, tap(context, MUTE))
                setOnClickPendingIntent(R.id.vol_down, tap(context, DOWN))
                setOnClickPendingIntent(R.id.vol_up, tap(context, UP))
            }
        }

        /** The volume as shown; [silent] = muted, with [level] the one before it. */
        class State(val level: Int, val max: Int, val silent: Boolean)

        fun state(context: Context): State {
            val am = context.getSystemService(AudioManager::class.java)
            read(am)
            return State(level, am.getStreamMaxVolume(STREAM), muted && level > 0)
        }

        fun setLevel(context: Context, to: Int) {
            val am = context.getSystemService(AudioManager::class.java)
            read(am)
            val v = to.coerceIn(0, am.getStreamMaxVolume(STREAM))
            if (muted) am.adjustStreamVolume(STREAM, AudioManager.ADJUST_UNMUTE, 0)
            am.setStreamVolume(STREAM, v, 0)
            level = v
            update(context)
        }

        fun toggleMute(context: Context) {
            context.getSystemService(AudioManager::class.java)
                .adjustStreamVolume(STREAM, AudioManager.ADJUST_TOGGLE_MUTE, 0)
            update(context)
        }

        private fun mix(a: Int, b: Int) = Color.rgb(
            (Color.red(a) + Color.red(b)) / 2, (Color.green(a) + Color.green(b)) / 2, (Color.blue(a) + Color.blue(b)) / 2)

        private fun read(am: AudioManager) {
            muted = am.isStreamMute(STREAM)
            val v = am.getStreamVolume(STREAM)
            if (!muted || v > 0) level = v
        }

        private fun tap(context: Context, what: Int): PendingIntent = PendingIntent.getBroadcast(
            context, what,
            Intent(context, VolumeWidget::class.java).setAction(ACTION).putExtra(EXTRA, what)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

class VolumeWidgetRow : VolumeWidget()
class VolumeWidgetRising : VolumeWidget()
/** Twelve blocks now; the name stays so that a widget already on the home screen keeps working. */
class VolumeWidgetVertical10 : VolumeWidget()
class VolumeWidgetVertical5 : VolumeWidget()
class VolumeWidgetVerticalPlain : VolumeWidget()
class VolumeIconSpeaker : VolumeWidget()
class VolumeIconRing : VolumeWidget()
class VolumeIconTile : VolumeWidget()
class VolumeIconNumber : VolumeWidget()
