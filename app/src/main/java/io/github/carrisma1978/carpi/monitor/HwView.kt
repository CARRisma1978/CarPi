package io.github.carrisma1978.carpi.monitor

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import io.github.carrisma1978.carpi.Prefs
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.RemoteViews
import android.widget.TextView
import io.github.carrisma1978.carpi.R
import java.util.Locale

/** Fills the hw_monitor layout, either as RemoteViews (widget) or as a real view (overlay, panel). */
object HwView {
    private interface Sink {
        fun text(id: Int, s: String)
        fun color(id: Int, c: Int)
        fun progress(id: Int, p: Int)
        fun barColor(id: Int, c: Int)
        fun visible(id: Int, v: Boolean)
        fun bgAlpha(a: Int)
    }

    private val BARS = listOf(
        R.id.hw_bar_c0 to R.id.hw_val_c0, R.id.hw_bar_c1 to R.id.hw_val_c1,
        R.id.hw_bar_c2 to R.id.hw_val_c2, R.id.hw_bar_c3 to R.id.hw_val_c3,
    )
    private val ALL_BARS = BARS.map { it.first } + R.id.hw_bar_ram + R.id.hw_bar_sd

    fun bind(rv: RemoteViews, s: HwSnapshot?, prefs: Prefs) = fill(object : Sink {
        override fun text(id: Int, s: String) = rv.setTextViewText(id, s)
        override fun color(id: Int, c: Int) = rv.setTextColor(id, c)
        override fun progress(id: Int, p: Int) = rv.setProgressBar(id, 100, p, false)
        override fun barColor(id: Int, c: Int) {
            if (Build.VERSION.SDK_INT >= 31) rv.setColorStateList(id, "setProgressTintList", ColorStateList.valueOf(c))
        }
        override fun visible(id: Int, v: Boolean) = rv.setViewVisibility(id, if (v) View.VISIBLE else View.GONE)
        override fun bgAlpha(a: Int) = rv.setInt(R.id.hw_bg, "setImageAlpha", a)
    }, s, prefs)

    fun bind(root: View, s: HwSnapshot?, prefs: Prefs) = fill(object : Sink {
        override fun text(id: Int, s: String) { root.findViewById<TextView>(id).text = s }
        override fun color(id: Int, c: Int) = root.findViewById<TextView>(id).setTextColor(c)
        override fun progress(id: Int, p: Int) { root.findViewById<ProgressBar>(id).progress = p }
        override fun barColor(id: Int, c: Int) {
            root.findViewById<ProgressBar>(id).progressTintList = ColorStateList.valueOf(c)
        }
        override fun visible(id: Int, v: Boolean) {
            root.findViewById<View>(id).visibility = if (v) View.VISIBLE else View.GONE
        }
        override fun bgAlpha(a: Int) { root.findViewById<ImageView>(R.id.hw_bg).imageAlpha = a }
    }, s, prefs)

    private fun fill(k: Sink, s: HwSnapshot?, prefs: Prefs) {
        k.bgAlpha(prefs.hwOpacity.coerceIn(0, 100) * 255 / 100)
        val bar = prefs.hwBarColor
        ALL_BARS.forEach { k.barColor(it, bar) }
        if (s == null) return

        val t = s.tempC
        k.text(R.id.hw_temp, if (t == null) "-- °C" else "${t.toInt()} °C")
        k.color(R.id.hw_temp, when {
            t == null -> GREY
            t >= 75 -> RED
            t >= 60 -> AMBER
            else -> WHITE
        })
        k.text(R.id.hw_fan, when (s.fanOn) { true -> "Fan ON"; false -> "Fan off"; null -> "Fan --" })
        k.color(R.id.hw_fan, if (s.fanOn == true) GREEN else GREY)

        val warn = HwSnapshot.throttleText(s.throttleNow)
        k.visible(R.id.hw_warn, warn.isNotEmpty())
        k.visible(R.id.hw_warn_text, warn.isNotEmpty())
        k.text(R.id.hw_warn_text, warn)

        BARS.forEachIndexed { i, (bar, value) ->
            val p = s.cores.getOrElse(i) { 0 }
            k.progress(bar, p)
            k.text(value, "$p %")
        }
        k.progress(R.id.hw_bar_ram, s.ramPercent)
        k.text(R.id.hw_val_ram, String.format(Locale.UK, "%.1f GB", s.ramUsedMb / 1024f))
        k.progress(R.id.hw_bar_sd, s.sdPercent)
        k.text(R.id.hw_val_sd, String.format(Locale.UK, "%.0f GB", s.sdUsedGb))
    }

    private val WHITE = Color.WHITE
    private val GREY = Color.parseColor("#9E9E9E")
    private val GREEN = Color.parseColor("#66BB6A")
    private val AMBER = Color.parseColor("#FFB300")
    private val RED = Color.parseColor("#EF5350")
}
