package io.github.carrisma1978.carpi.swc

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import io.github.carrisma1978.carpi.Prefs
import io.github.carrisma1978.carpi.Root
import io.github.carrisma1978.carpi.calls.CallLink
import io.github.carrisma1978.carpi.display.Dimmer
import java.util.concurrent.Executors

/** Carries out a button's action. */
object SwcActions {
    private const val TAG = "CarPiSwc"
    private val worker = Executors.newSingleThreadExecutor()

    fun run(context: Context, action: SwcAction, app: String) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AudioManager::class.java)
        Log.i(TAG, "action ${action.name} $app")
        when (action) {
            SwcAction.NONE, SwcAction.REPEAT -> {}
            SwcAction.VOL_UP -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            SwcAction.VOL_DOWN -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            SwcAction.MUTE -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
            SwcAction.PLAY_PAUSE -> mediaKey(am, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            SwcAction.NEXT -> mediaKey(am, KeyEvent.KEYCODE_MEDIA_NEXT)
            SwcAction.PREVIOUS -> mediaKey(am, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            SwcAction.LAUNCH -> launch(ctx, app)
            SwcAction.NAV -> launch(ctx, SwcConfig.navApp(Prefs(ctx)).ifEmpty { SwcConfig.GOOGLE_MAPS })
            SwcAction.HOME -> worker.execute { Root.run("input keyevent 3") }
            SwcAction.BACK -> worker.execute { Root.run("input keyevent 4") }
            SwcAction.DIM -> Dimmer.setOn(ctx, !Prefs(ctx).dimOn)
            SwcAction.CALL_ANSWER -> CallLink.accept()
            SwcAction.CALL_DECLINE -> CallLink.decline()
            SwcAction.CALL_ANSWER_END -> CallLink.answerOrEnd()
        }
    }

    private fun mediaKey(am: AudioManager, code: Int) {
        val t = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
    }

    private fun launch(ctx: Context, pkg: String) {
        if (pkg.isEmpty()) return
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return
        // Background starts are blocked for normal apps; root's "am start" is not.
        val comp = i.component?.flattenToShortString() ?: return
        worker.execute { Root.run("am start -n $comp") }
    }

    /** Apps that can show a map location (navigation apps): package to label. */
    fun navApps(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        val q = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=petrol"))
        return pm.queryIntentActivities(q, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { pm.getLaunchIntentForPackage(it.first) != null }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }

    /** Launcher apps: package to label, sorted by label. */
    fun launcherApps(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(q, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }
}
