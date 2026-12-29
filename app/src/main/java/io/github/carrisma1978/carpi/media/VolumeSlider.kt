package io.github.carrisma1978.carpi.media

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.monitor.HwOverlay
import kotlin.concurrent.thread
import kotlin.math.floor

/**
 * The wide volume slider a tap on a volume icon opens, over any app: one block per volume step,
 * three quarters of the screen wide, near the top, in the middle or near the bottom, with − and + at the ends (hold to keep going).
 * Drag or tap the blocks; the speaker mutes. It closes
 * a set time after the last touch (Media Player page), or at a tap anywhere else. Main thread only.
 */
object VolumeSlider {
    private const val TAG = "CarPiVolume"
    /** Clearer than this and the blocks are hard to see over a map. */
    private const val MIN_OPACITY = 92
    private val main = Handler(Looper.getMainLooper())
    private var view: SliderView? = null
    private val close = Runnable { hide() }

    fun show(context: Context) {
        val ctx = context.applicationContext
        if (view != null) { hide(); return }
        if (!Settings.canDrawOverlays(ctx)) {
            thread { if (HwOverlay.grantPermission(ctx)) main.post { open(ctx) } else Log.w(TAG, "no overlay permission") }
        } else open(ctx)
    }

    /** The volume or the look has changed. */
    fun refresh() { view?.invalidate() }

    private fun open(ctx: Context) {
        if (view != null || !Settings.canDrawOverlays(ctx)) return
        val v = SliderView(ctx)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            windowAnimations = android.R.style.Animation_Toast
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        }
        try {
            ctx.getSystemService(WindowManager::class.java).addView(v, lp)
            view = v
            closeLater(ctx)
        } catch (e: Exception) {
            Log.w(TAG, "slider failed", e)
        }
    }

    private fun closeLater(ctx: Context) {
        main.removeCallbacks(close)
        main.postDelayed(close, Prefs(ctx).volSliderSeconds.coerceIn(2, 10) * 1000L)
    }

    fun hide() {
        main.removeCallbacks(close)
        val v = view ?: return
        view = null
        try { v.context.getSystemService(WindowManager::class.java).removeView(v) } catch (_: Exception) {}
    }

    /** Drawn on a 768 × 110 grid, scaled to three quarters of the screen's width. */
    private class SliderView(context: Context) : View(context) {
        private val prefs = Prefs(context)
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private var dragging = false
        private var step = 0   // −1 or +1 while a button is held
        private val repeat = object : Runnable {
            override fun run() {
                if (step == 0 || view !== this@SliderView) return
                nudge()
                main.postDelayed(this, REPEAT_MS)
            }
        }
        private val unit get() = width * 0.75f / W
        /** The panel's top edge: 64 dp from the top, centred, or clear of the taskbar. */
        private val panelTop: Float get() {
            val dp = resources.displayMetrics.density
            return when (prefs.volSliderPosition) {
                0 -> 64 * dp
                2 -> height - 120 * dp - H * unit
                else -> (height - H * unit) / 2
            }
        }

        init { contentDescription = "Volume slider" }

        override fun onDraw(canvas: Canvas) {
            val s = VolumeWidget.state(context)
            canvas.save()
            canvas.translate(width / 8f, panelTop)
            canvas.scale(unit, unit)
            p.color = VolumeArt.navy(prefs.volOpacity.coerceAtLeast(MIN_OPACITY))
            canvas.drawRoundRect(RectF(0f, 0f, W, H), 26f, 26f, p)
            button(canvas, 14f, false)
            button(canvas, W - 14f - BTN_W, true)
            VolumeArt.speaker(canvas, 130f, 55f, 2f, if (s.silent) 0f else s.level / s.max.toFloat())
            val pitch = BLOCKS_W / s.max
            for (i in 0 until s.max) {
                val rise = 32.4f * i / (s.max - 1).coerceAtLeast(1)
                p.color = if (i >= s.level) VolumeArt.OFF else if (s.silent) VolumeArt.MUTED else prefs.volBarColor
                canvas.drawRoundRect(RectF(X0 + i * pitch, 60f - rise, X0 + i * pitch + pitch * 0.75f, 80f), 3.5f, 3.5f, p)
            }
            if (s.silent) VolumeArt.text(canvas, "Muted", 636f, 63f, 22f)
            else VolumeArt.text(canvas, "${s.level}", 636f, 67f, 34f)
            canvas.restore()
        }

        private fun button(canvas: Canvas, x: Float, plus: Boolean) {
            p.color = if (step == (if (plus) 1 else -1)) BUTTON_HELD else BUTTON
            canvas.drawRoundRect(RectF(x, 14f, x + BTN_W, H - 14f), 16f, 16f, p)
            p.color = Color.WHITE
            val cx = x + BTN_W / 2
            canvas.drawRoundRect(RectF(cx - 13, 52.5f, cx + 13, 57.5f), 2f, 2f, p)
            if (plus) canvas.drawRoundRect(RectF(cx - 2.5f, 42f, cx + 2.5f, 68f), 2f, 2f, p)
        }

        private fun nudge() {
            val s = VolumeWidget.state(context)
            val n = (s.level + step).coerceIn(0, s.max)
            if (n != s.level || s.silent) VolumeWidget.setLevel(context, n)
        }

        private fun hold(by: Int) {
            step = by
            nudge()
            invalidate()
            main.postDelayed(repeat, HOLD_MS)
        }

        private fun release() {
            step = 0
            main.removeCallbacks(repeat)
            invalidate()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val x = (e.x - width / 8f) / unit
            val y = (e.y - panelTop) / unit
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (x < 0 || x > W || y < 0 || y > H) { hide(); return true }
                    main.removeCallbacks(close)
                    if (x < 14 + BTN_W + 6) hold(-1)
                    else if (x > W - 14 - BTN_W - 6) hold(1)
                    else if (x < X0 - 6) VolumeWidget.toggleMute(context)
                    else if (x <= X0 + BLOCKS_W) { dragging = true; to(x, 1) }
                }
                MotionEvent.ACTION_MOVE -> if (dragging) to(x, 0)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = false; release(); VolumeSlider.closeLater(context) }
            }
            return true
        }

        private fun to(x: Float, least: Int) {
            val s = VolumeWidget.state(context)
            val n = (floor((x - X0) / BLOCKS_W * s.max).toInt() + 1).coerceIn(least, s.max)
            if (n != s.level || s.silent) VolumeWidget.setLevel(context, n)
        }

        private companion object {
            const val W = 768f
            const val H = 110f
            const val X0 = 170f
            const val BLOCKS_W = 425f
            const val BTN_W = 74f
            const val HOLD_MS = 450L
            const val REPEAT_MS = 130L
            val BUTTON = Color.parseColor("#263050")
            val BUTTON_HELD = Color.parseColor("#3D4C7A")
        }
    }
}
