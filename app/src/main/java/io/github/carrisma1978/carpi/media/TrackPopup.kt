package io.github.carrisma1978.carpi.media

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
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
 * Track popup, layout A (card): album art on the left, title / artist / album on the right.
 * An overlay styled like a toast: centred left-right, near the top, centre or near the bottom,
 * not touchable, fades out after Prefs.popupSeconds. Main thread only.
 */
object TrackPopup {
    private const val TAG = "CarPiMedia"
    /** Width limits, percent of the screen width. */
    const val MIN_WIDTH = 35
    const val MAX_WIDTH = 95
    private val main = Handler(Looper.getMainLooper())
    private var card: View? = null
    private var artView: ImageView? = null
    private var shownKey: String? = null
    private val hideRunnable = Runnable { hide() }

    fun show(context: Context, t: Track) {
        val ctx = context.applicationContext
        if (!Settings.canDrawOverlays(ctx)) { Log.w(TAG, "no overlay permission"); return }
        val prefs = Prefs(ctx)
        removeNow(ctx)

        val dp = { n: Int ->
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, n.toFloat(), ctx.resources.displayMetrics).toInt()
        }
        fun line(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(ctx).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setTextColor(color)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            if (bold) typeface = Typeface.DEFAULT_BOLD
            visibility = if (s.isEmpty()) View.GONE else View.VISIBLE
        }

        val v = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 20, 20, 20))
                cornerRadius = dp(14).toFloat()
            }
            if (prefs.popupArt) {
                val iv = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    clipToOutline = true
                    outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                    background = GradientDrawable().apply {
                        setColor(Color.argb(255, 50, 50, 50)); cornerRadius = dp(8).toFloat()
                    }
                    if (t.art != null) setImageBitmap(t.art) else setImageResource(R.drawable.ic_carpi)
                }
                artView = iv
                addView(iv, LinearLayout.LayoutParams(dp(70), dp(70)).apply { marginEnd = dp(14) })
            }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(line(t.title, 20f, Color.WHITE, bold = true))
                addView(line(t.artist, 17f, Color.argb(255, 230, 230, 230)))
                addView(line(t.album, 15f, Color.argb(255, 158, 158, 158)))
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }

        val lp = WindowManager.LayoutParams(
            ctx.resources.displayMetrics.widthPixels * prefs.popupWidth.coerceIn(MIN_WIDTH, MAX_WIDTH) / 100,
            WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL or when (prefs.popupPosition) {
                1 -> Gravity.CENTER_VERTICAL
                2 -> Gravity.BOTTOM
                else -> Gravity.TOP
            }
            y = if (prefs.popupPosition == 1) 0 else dp(64)
            windowAnimations = android.R.style.Animation_Toast
        }
        try {
            ctx.getSystemService(WindowManager::class.java).addView(v, lp)
            card = v
            shownKey = t.key
            main.postDelayed(hideRunnable, prefs.popupSeconds.coerceIn(2, 10) * 1000L)
        } catch (e: Exception) {
            Log.w(TAG, "popup failed", e)
        }
    }

    /** The album art arrived after the popup was shown: put it in. */
    fun updateArt(t: Track) = main.post {
        if (shownKey == t.key && t.art != null) artView?.setImageBitmap(t.art)
    }

    private fun hide() {
        val v = card ?: return
        removeNow(v.context)
    }

    private fun removeNow(ctx: Context) {
        main.removeCallbacks(hideRunnable)
        val v = card ?: return
        card = null; artView = null; shownKey = null
        try { ctx.applicationContext.getSystemService(WindowManager::class.java).removeView(v) } catch (_: Exception) {}
    }
}
