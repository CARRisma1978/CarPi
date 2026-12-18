package io.github.carrisma1978.carpi.power

import android.content.Context
import io.github.carrisma1978.carpi.Root
import java.io.File
import java.security.MessageDigest

/**
 * Installs, updates and (re)starts the CarPiHAT script that ships in the app's assets.
 * The installed copy is compared with the bundled one by md5, so the panel can say
 * "installed" or "update available" without any version numbers.
 */
object ScriptInstaller {
    private const val ASSET = "carpihat_ign.sh"
    const val BACKUP = "/data/adb/carpihat_ign.sh.bak"   // outside service.d, so Magisk never runs it

    fun bundled(context: Context): ByteArray = context.assets.open(ASSET).use { it.readBytes() }

    fun bundledMd5(context: Context): String =
        MessageDigest.getInstance("MD5").digest(bundled(context)).joinToString("") { "%02x".format(it) }

    /**
     * Copies the bundled script into place (keeping a backup of any existing one),
     * stops the running copy and starts the new one. Returns an error or null.
     * Blocking: call off the main thread.
     */
    fun installAndStart(context: Context): String? {
        val tmp = File(context.cacheDir, ASSET)
        tmp.writeBytes(bundled(context))
        val s = CarConf.SCRIPT
        val r = Root.run(
            "mkdir -p /data/adb/service.d && chmod 755 /data/adb/service.d",
            "[ -f $s ] && cp -p $s $BACKUP",
            "cp ${tmp.absolutePath} $s.tmp && chmod 755 $s.tmp && mv $s.tmp $s && echo INSTALLED",
        )
        tmp.delete()
        if (!r.out.contains("INSTALLED")) return "Could not install the script (${r.err.ifEmpty { "exit ${r.code}" }})"
        return restart()
    }

    /**
     * Stops any running copy and starts the installed script in the background,
     * the same way Magisk would at boot. Returns an error or null.
     */
    fun restart(): String? {
        val s = CarConf.SCRIPT
        val r = Root.run(
            "pkill -f carpihat_ign.sh; sleep 1",
            "BB=/data/adb/magisk/busybox; if [ -x \$BB ]; then SH=\"\$BB sh\"; else SH=sh; fi",
            "setsid \$SH $s </dev/null >/dev/null 2>&1 &",
            "sleep 2; pgrep -f carpihat_ign.sh >/dev/null && echo STARTED",
        )
        return if (r.out.contains("STARTED")) null else "The script did not start (${r.err.ifEmpty { "exit ${r.code}" }})"
    }
}
