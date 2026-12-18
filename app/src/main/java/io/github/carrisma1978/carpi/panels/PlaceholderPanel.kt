package io.github.carrisma1978.carpi.panels

import android.app.Activity
import android.view.View
import android.widget.LinearLayout
import io.github.carrisma1978.carpi.Section

/** Stand-in for a section that is not built yet. */
class PlaceholderPanel(activity: Activity, private val section: Section) : Panel(activity) {
    override fun createView(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(text(section.summary, 20f))
        addView(text("Coming in build step ${section.buildStep}.", 18f, dim = true).apply {
            setPadding(0, dp(24), 0, 0)
        })
    }
}
