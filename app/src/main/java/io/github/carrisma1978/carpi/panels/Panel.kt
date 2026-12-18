package io.github.carrisma1978.carpi.panels

import android.app.Activity
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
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
}
