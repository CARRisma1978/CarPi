package io.github.carrisma1978.carpi.media

import android.app.AppOpsManager
import android.content.ComponentName
import android.os.Process
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import io.github.carrisma1978.carpi.Root

/**
 * Notification access is what Android requires before an app may read other apps' media
 * sessions (track title, artist, art). CarPi reads no notifications; it only starts the
 * media watcher while access is granted.
 */
class MediaListener : NotificationListenerService() {
    override fun onListenerConnected() { MediaWatcher.start(this) }
    override fun onListenerDisconnected() { MediaWatcher.stop() }

    companion object {
        fun component(context: Context) = ComponentName(context, MediaListener::class.java)

        fun isAllowed(context: Context): Boolean {
            val list = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
            return list.split(':').any { ComponentName.unflattenFromString(it) == component(context) }
        }

        fun usageAllowed(context: Context): Boolean {
            val aom = context.getSystemService(AppOpsManager::class.java)
            return aom.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) ==
                AppOpsManager.MODE_ALLOWED
        }

        /** Everything the popup needs: media sessions, which app is in front, and drawing over apps. */
        fun allAllowed(context: Context) =
            isAllowed(context) && usageAllowed(context) && Settings.canDrawOverlays(context)

        /**
         * Grants notification access (for media sessions), usage access (to see which app is
         * in front) and "Display over other apps" with root. Off the main thread.
         */
        fun grantAccess(context: Context): Boolean {
            val pkg = context.packageName
            val r = Root.run(
                "cmd notification allow_listener ${component(context).flattenToString()} && " +
                    "appops set $pkg GET_USAGE_STATS allow && " +
                    "appops set $pkg SYSTEM_ALERT_WINDOW allow"
            )
            return r.ok
        }
    }
}
