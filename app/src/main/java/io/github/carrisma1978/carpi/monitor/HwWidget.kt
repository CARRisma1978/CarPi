package io.github.carrisma1978.carpi.monitor

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import io.github.carrisma1978.carpi.CarPiService
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.R

/** Home-screen HW monitor widget. The CarPi service updates it every few seconds while the screen is on. */
class HwWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, HwMonitor.last)
        CarPiService.start(context)
        HwMonitor.refreshNow()
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int,
                                           options: android.os.Bundle) {
        // Logged so the launcher's cell sizes can be checked with adb logcat -s CarPiHw.
        android.util.Log.i("CarPiHw", "widget size: width ${options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)}–" +
            "${options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)} dp, height " +
            "${options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)}–" +
            "${options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)} dp")
        update(context, HwMonitor.last)
    }

    override fun onEnabled(context: Context) {
        CarPiService.start(context)
        HwMonitor.refreshNow()
    }

    companion object {
        fun ids(context: Context): IntArray = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, HwWidget::class.java))

        fun update(context: Context, s: HwSnapshot?) {
            val ids = ids(context)
            if (ids.isEmpty()) return
            val rv = RemoteViews(context.packageName, R.layout.hw_monitor)
            HwView.bind(rv, s, Prefs(context))
            AppWidgetManager.getInstance(context).updateAppWidget(ids, rv)
        }
    }
}
