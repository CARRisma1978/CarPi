package io.github.carrisma1978.carpi

import android.app.Activity
import android.content.ClipData
import android.view.DragEvent
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.carrisma1978.carpi.panels.Panel

/**
 * Layout C: a side menu of sections on the left, the chosen section's panel on the right.
 * Built in code (no AndroidX), sized for the 1024x600 screen at density 160 (1 dp = 1 px).
 */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var panelTitle: TextView
    private lateinit var panelHost: FrameLayout
    private val menuRows = mutableMapOf<Section, TextView>()
    private var current: Section? = null
    private var currentPanel: Panel? = null
    private var resumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        CarPiService.start(this)
        setContentView(buildLayout())
        select(Section.fromId(prefs.lastSection))
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        io.github.carrisma1978.carpi.swc.SwcEngine.appInFront = true
        currentPanel?.onShown()
    }

    override fun onPause() {
        resumed = false
        io.github.carrisma1978.carpi.swc.SwcEngine.appInFront = false
        currentPanel?.onHidden()
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        currentPanel?.onActivityResult(requestCode, resultCode, data)
    }

    private fun select(section: Section) {
        if (section == current) return
        currentPanel?.onHidden()
        current = section
        prefs.lastSection = section.id

        menuRows.forEach { (s, row) ->
            val on = s == section
            row.setBackgroundColor(getColor(if (on) R.color.menu_selected else R.color.menu_bg))
            row.typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }

        panelTitle.text = section.title
        val panel = section.createPanel(this)
        panelHost.removeAllViews()
        panelHost.addView(panel.createView())
        currentPanel = panel
        if (resumed) panel.onShown()
    }

    private fun buildLayout(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(buildMenu(), LinearLayout.LayoutParams(dp(240), MATCH_PARENT))
        addView(View(context).apply { setBackgroundColor(getColor(R.color.divider)) },
            LinearLayout.LayoutParams(dp(1), MATCH_PARENT))
        addView(buildPanelArea(), LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
    }

    private fun buildMenu(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(getColor(R.color.menu_bg))

        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_carpi) },
                LinearLayout.LayoutParams(dp(36), dp(36)))
            addView(TextView(context).apply {
                text = getString(R.string.app_name)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                setTextColor(getColor(R.color.text))
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(12), 0, 0, 0)
            })
        }, LinearLayout.LayoutParams(MATCH_PARENT, dp(64)))

        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (section in prefs.menuOrder) {
            val row = TextView(context).apply {
                text = section.title
                tag = section
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                setTextColor(getColor(R.color.text))
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), 0, dp(12), 0)
                isClickable = true
                setOnClickListener { select(section) }
                // Long-press picks the row up; drag it up or down and let go to re-order.
                setOnLongClickListener { v ->
                    v.startDragAndDrop(ClipData.newPlainText("section", section.id),
                        View.DragShadowBuilder(v), section, 0)
                    v.alpha = 0.3f
                    true
                }
            }
            menuRows[section] = row
            // Rows share the remaining height equally, so all of them fit without scrolling.
            list.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        list.setOnDragListener { _, e -> onMenuDrag(list, e) }
        addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
    }

    /** Moves the dragged row to the slot under the finger as it moves; saves the order on release. */
    private fun onMenuDrag(list: LinearLayout, e: DragEvent): Boolean {
        val row = (e.localState as? Section)?.let { menuRows[it] } ?: return false
        when (e.action) {
            DragEvent.ACTION_DRAG_LOCATION -> {
                val n = list.childCount
                val slot = (e.y / (list.height.toFloat() / n)).toInt().coerceIn(0, n - 1)
                if (list.indexOfChild(row) != slot) {
                    val lp = row.layoutParams
                    list.removeView(row)
                    list.addView(row, slot, lp)
                }
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                row.alpha = 1f
                prefs.menuOrder = (0 until list.childCount).map { list.getChildAt(it).tag as Section }
            }
        }
        return true
    }

    private fun buildPanelArea(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(32), 0, dp(32), 0)
        panelTitle = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            setTextColor(getColor(R.color.text))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
        }
        addView(panelTitle, LinearLayout.LayoutParams(MATCH_PARENT, dp(64)))
        panelHost = FrameLayout(context)
        addView(ScrollView(context).apply {
            addView(panelHost, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()
}
