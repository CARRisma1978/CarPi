package io.github.carrisma1978.carpi.panels

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import io.github.carrisma1978.carpi.R

/** One section's content, shown in the right-hand panel. */
abstract class Panel(protected val activity: Activity) {
    abstract fun createView(): View

    /** Called after the view is on screen / before it is removed. */
    open fun onShown() {}
    open fun onHidden() {}

    /** Result of an activity this panel started with startActivityForResult. */
    open fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {}

    protected fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), activity.resources.displayMetrics
    ).toInt()

    protected fun text(s: CharSequence, sizeSp: Float = 18f, dim: Boolean = false, bold: Boolean = false) =
        TextView(activity).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(activity.getColor(if (dim) R.color.text_dim else R.color.text))
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    /** A setting with a hint, − and +. */
    protected fun stepRow(parent: LinearLayout, label: String, hint: String, unit: String,
                        min: Int, max: Int, step: Int, start: Int, onChange: (Int) -> Unit) {
        var current = start.coerceIn(min, max)
        val value = text("$current $unit", 22f, bold = true).apply { gravity = Gravity.CENTER }
        fun change(d: Int) {
            val n = (current + d).coerceIn(min, max)
            if (n != current) { current = n; value.text = "$n $unit"; onChange(n) }
        }
        parent.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(label, 18f))
                addView(text(hint, 13f, dim = true))
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(Button(activity).apply { text = "−"; textSize = 18f; setOnClickListener { change(-step) } },
                LinearLayout.LayoutParams(dp(64), dp(52)))
            addView(value, LinearLayout.LayoutParams(dp(90), WRAP_CONTENT))
            addView(Button(activity).apply { text = "+"; textSize = 18f; setOnClickListener { change(step) } },
                LinearLayout.LayoutParams(dp(64), dp(52)))
        })
    }

    /** "Bar Colour" and nine round swatches; the chosen one has a white ring. */
    protected fun colourRow(parent: LinearLayout, current: () -> Int, onPick: (Int) -> Unit) {
        val swatches = mutableListOf<Pair<View, Int>>()
        fun mark() = swatches.forEach { (v, c) ->
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(c)
                if (c == current()) setStroke(dp(4), Color.WHITE)
            }
        }
        // Label on its own line: all nine swatches did not fit beside it.
        parent.addView(text("Bar Colour", 18f).apply { setPadding(0, dp(6), 0, 0) })
        parent.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            BAR_COLOURS.forEach { c ->
                val sw = View(activity)
                swatches += sw to c
                sw.setOnClickListener { onPick(c); mark() }
                addView(sw, LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(8) })
            }
        })
        mark()
    }

    private companion object {
        /** Pink (default), red, orange, amber, green, teal, blue, purple, white. */
        val BAR_COLOURS = listOf(
            0xFFC2185B, 0xFFE53935, 0xFFFB8C00, 0xFFFFB300, 0xFF43A047,
            0xFF00897B, 0xFF1E88E5, 0xFF8E24AA, 0xFFE0E0E0,
        ).map { it.toInt() }
    }
}
