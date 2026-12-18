package io.github.carrisma1978.carpi.monitor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.R
import io.github.carrisma1978.carpi.Root
import kotlin.math.abs

/**
 * The HW monitor as a small box on top of every app. Long-press it and drag to move it;
 * the position is saved. Taps elsewhere on the screen reach the app underneath.
 * Needs "Display over other apps", which CarPi grants itself with root. Main thread only.
 */
object HwOverlay {
    private const val TAG = "CarPiHw"
    private var view: View? = null
    private val main = Handler(Looper.getMainLooper())

    fun canShow(context: Context) = Settings.canDrawOverlays(context)

    /** Grants "Display over other apps" with root. Call off the main thread. */
    fun grantPermission(context: Context): Boolean =
        Root.run("appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow").ok

    /** Shows or hides the overlay to match the settings. */
    fun sync(context: Context) {
        val ctx = context.applicationContext
        val prefs = Prefs(ctx)
        hide(ctx)
        if (!prefs.overlayOn || !canShow(ctx)) return
        val wm = ctx.getSystemService(WindowManager::class.java)
        val v = LayoutInflater.from(ctx).inflate(R.layout.hw_monitor, null)
        HwView.bind(v, HwMonitor.last, prefs)
        val dp = { n: Int ->
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, n.toFloat(), ctx.resources.displayMetrics).toInt()
        }
        val screenW = ctx.resources.displayMetrics.widthPixels
        val lp = WindowManager.LayoutParams(
            dp(240), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (prefs.overlayX >= 0) prefs.overlayX else screenW - dp(240) - dp(8)
            y = if (prefs.overlayY >= 0) prefs.overlayY else dp(56)
        }
        makeDraggable(ctx, wm, v, lp)
        try {
            wm.addView(v, lp)
            view = v
        } catch (e: Exception) {
            Log.w(TAG, "overlay failed", e)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeDraggable(ctx: Context, wm: WindowManager, v: View, lp: WindowManager.LayoutParams) {
        val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        var downX = 0f; var downY = 0f
        var startX = 0; var startY = 0
        var dragging = false
        var waiting = false
        val startDrag = Runnable {
            waiting = false
            dragging = true
            v.alpha = 0.7f
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = lp.x; startY = lp.y
                    dragging = false
                    waiting = true
                    main.postDelayed(startDrag, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (dragging) {
                        val m = ctx.resources.displayMetrics
                        lp.x = (startX + dx.toInt()).coerceIn(0, (m.widthPixels - v.width).coerceAtLeast(0))
                        lp.y = (startY + dy.toInt()).coerceIn(0, (m.heightPixels - v.height).coerceAtLeast(0))
                        try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                    } else if (waiting && (abs(dx) > slop || abs(dy) > slop)) {
                        waiting = false               // moved before the long-press: not a drag
                        main.removeCallbacks(startDrag)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(startDrag)
                    waiting = false
                    if (dragging) {
                        dragging = false
                        v.alpha = 1f
                        Prefs(ctx).apply { overlayX = lp.x; overlayY = lp.y }
                    }
                }
            }
            true
        }
    }

    fun hide(context: Context) {
        val v = view ?: return
        view = null
        try {
            context.applicationContext.getSystemService(WindowManager::class.java).removeView(v)
        } catch (_: Exception) {}
    }

    fun update(context: Context, s: HwSnapshot) {
        view?.let { HwView.bind(it, s, Prefs(context)) }
    }
}
