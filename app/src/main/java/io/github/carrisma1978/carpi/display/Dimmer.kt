package io.github.carrisma1978.carpi.display

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import android.util.Log
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.Root
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Screen dim on/off and levels (stored in Prefs), applied to the backlight.
 * Shared by the Dim tile, the Display & night panel, the boot receiver and the CarPi service.
 *
 * Android's brightness slider is linked both ways: slider 0-100 % = backlight 10-100 %.
 * CarPi moves the slider when Dim or a level changes; moving the slider sets the level
 * that is active (dim level while dimmed, otherwise the normal level).
 */
object Dimmer {
    private const val TAG = "CarPiDim"
    private val worker = Executors.newSingleThreadExecutor()
    private val sliderPending = AtomicBoolean(false)

    /** Brightness that should be on the screen now. */
    fun target(prefs: Prefs) = Backlight.snap(if (prefs.dimOn) prefs.dimLevel else prefs.normalLevel)

    /** Turns dimming on/off, applies it and refreshes the tile. onDone gets an error or null (worker thread). */
    fun setOn(context: Context, on: Boolean, onDone: ((String?) -> Unit)? = null) {
        val ctx = context.applicationContext
        Prefs(ctx).dimOn = on
        refreshTile(ctx)
        apply(ctx, onDone)
    }

    /** Sends the current target brightness to the screen and moves the slider to match, in the background. */
    fun apply(context: Context, onDone: ((String?) -> Unit)? = null) {
        val ctx = context.applicationContext
        worker.execute {
            val level = target(Prefs(ctx))
            val err = Backlight.set(ctx, level)
            moveSlider(level)
            onDone?.invoke(err)
        }
    }

    /** Called by the CarPi service when the brightness slider changes. */
    fun onSliderMoved(context: Context) {
        val ctx = context.applicationContext
        // Dragging fires many changes: queue at most one read; it picks up the latest position.
        if (!sliderPending.compareAndSet(false, true)) return
        worker.execute {
            sliderPending.set(false)
            val pos = Root.run("cmd display get-brightness --unit percentage").out.trim().toFloatOrNull()
                ?: return@execute
            val level = sliderToLevel(pos)
            val prefs = Prefs(ctx)
            if (level == target(prefs)) return@execute   // our own move, or still the same level
            if (prefs.dimOn) prefs.dimLevel = level else prefs.normalLevel = level
            Backlight.set(ctx, level)?.let { Log.w(TAG, it) }
            refreshTile(ctx)
        }
    }

    private fun moveSlider(level: Int) {
        val pos = String.format(Locale.US, "%.1f", levelToSlider(level))
        val r = Root.run("cmd display set-brightness $pos --unit percentage")
        if (!r.ok) Log.w(TAG, "slider: ${r.err}")
    }

    /** Backlight level (10-100) as the Display panel's Level 1-10. */
    fun step(level: Int) = Backlight.snap(level) / Backlight.STEP

    /** Display panel Level 1-10 to the backlight level (10-100). */
    fun fromStep(step: Int) = step.coerceIn(1, 10) * Backlight.STEP

    /** Slider 0-100 % to the nearest of the screen's ten levels. */
    private fun sliderToLevel(pos: Float) = Backlight.snap(
        (Backlight.MIN + pos.coerceIn(0f, 100f) * (Backlight.MAX - Backlight.MIN) / 100f).roundToInt())

    private fun levelToSlider(level: Int) =
        (level - Backlight.MIN) * 100f / (Backlight.MAX - Backlight.MIN)

    private fun refreshTile(ctx: Context) =
        TileService.requestListeningState(ctx, ComponentName(ctx, DimTileService::class.java))
}
