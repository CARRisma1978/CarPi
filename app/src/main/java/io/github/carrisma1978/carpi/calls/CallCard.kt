package io.github.carrisma1978.carpi.calls

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.R

/**
 * The call card, layout B: a centred card over any app with the caller's name and number and
 * big round buttons (green Accept / red Decline while ringing, red End call during a call).
 * Main thread only.
 */
object CallCard {
    private const val TAG = "CarPiCalls"
    /** Width limits, percent of the screen width: the same as the Media player popup. */
    val MIN_WIDTH = io.github.carrisma1978.carpi.media.TrackPopup.MIN_WIDTH
    val MAX_WIDTH = io.github.carrisma1978.carpi.media.TrackPopup.MAX_WIDTH
    private val main = Handler(Looper.getMainLooper())
    private var card: View? = null
    private var timer: TextView? = null
    private var since = 0L
    private val tick = object : Runnable {
        override fun run() {
            val t = timer ?: return
            val s = (SystemClock.elapsedRealtime() - since) / 1000
            t.text = "%d:%02d".format(s / 60, s % 60)
            main.postDelayed(this, 1000)
        }
    }

    /** Shows (or refreshes) the card for CallLink's current call. */
    fun show(ctx: Context) {
        if (!Prefs(ctx).callCardOn) return
        val l = CallLink
        build(ctx, l.state, l.name, l.number, l.activeSince,
            onAccept = { l.accept() }, onDecline = { l.decline() })
    }

    /** A pretend incoming call, for the Calls panel. The buttons only close it. */
    fun showTest(ctx: Context) {
        build(ctx, CallLink.State.RINGING, "Test caller", "07700 900123", 0,
            onAccept = { hide(ctx) }, onDecline = { hide(ctx) })
    }

    fun hide(ctx: Context) {
        main.removeCallbacks(tick)
        val v = card ?: return
        card = null; timer = null
        try { ctx.applicationContext.getSystemService(WindowManager::class.java).removeView(v) } catch (_: Exception) {}
    }

    private fun build(
        context: Context, state: CallLink.State, name: String, number: String, activeSince: Long,
        onAccept: () -> Unit, onDecline: () -> Unit,
    ) {
        val ctx = context.applicationContext
        if (!Settings.canDrawOverlays(ctx)) { Log.w(TAG, "no overlay permission"); return }
        hide(ctx)
        if (state == CallLink.State.IDLE) return
        val dp = { n: Int ->
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, n.toFloat(), ctx.resources.displayMetrics).toInt()
        }
        fun line(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(ctx).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setTextColor(color)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            if (bold) typeface = Typeface.DEFAULT_BOLD
            visibility = if (s.isEmpty()) View.GONE else View.VISIBLE
        }
        fun roundButton(label: String, color: Int, icon: Int, onClick: () -> Unit) = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ImageView(ctx).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
                setPadding(dp(20), dp(20), dp(20), dp(20))
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
                setOnClickListener { onClick() }
            }, LinearLayout.LayoutParams(dp(88), dp(88)))
            addView(line(label, 16f, Color.WHITE).apply { setPadding(0, dp(6), 0, 0) })
        }

        val green = Color.rgb(46, 160, 67)
        val red = Color.rgb(211, 47, 47)
        val heading = when (state) {
            CallLink.State.RINGING -> "Incoming call"
            CallLink.State.DIALING -> "Calling…"
            else -> ""
        }
        val v = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(22), dp(28), dp(22))
            background = GradientDrawable().apply {
                setColor(Color.argb(240, 24, 24, 24))
                cornerRadius = dp(20).toFloat()
            }
            if (state == CallLink.State.ACTIVE) {
                timer = line("0:00", 18f, Color.rgb(129, 199, 132))
                addView(timer)
            } else addView(line(heading, 18f, Color.rgb(180, 180, 180)))
            addView(line(name.ifEmpty { number.ifEmpty { "Unknown caller" } }, 30f, Color.WHITE, bold = true)
                .apply { setPadding(0, dp(6), 0, 0) })
            if (name.isNotEmpty()) addView(line(number, 18f, Color.rgb(180, 180, 180)))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(0, dp(22), 0, 0)
                if (state == CallLink.State.RINGING) {
                    addView(roundButton("Accept", green, R.drawable.ic_call, onAccept),
                        LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(64) })
                    addView(roundButton("Decline", red, R.drawable.ic_call_end, onDecline))
                } else {
                    addView(roundButton("End call", red, R.drawable.ic_call_end, onDecline))
                }
            })
        }

        val pct = Prefs(ctx).callCardWidth.coerceIn(MIN_WIDTH, MAX_WIDTH)
        val lp = WindowManager.LayoutParams(
            ctx.resources.displayMetrics.widthPixels * pct / 100, WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            windowAnimations = android.R.style.Animation_Toast
        }
        try {
            ctx.getSystemService(WindowManager::class.java).addView(v, lp)
            card = v
            if (state == CallLink.State.ACTIVE) { since = activeSince; tick.run() }
        } catch (e: Exception) {
            Log.w(TAG, "call card failed", e)
        }
    }
}
