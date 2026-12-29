package io.github.carrisma1978.carpi

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import io.github.carrisma1978.carpi.power.CarConf
import io.github.carrisma1978.carpi.startup.BootApps
import io.github.carrisma1978.carpi.startup.StorageClean

/**
 * Export / Import settings, as in CarPi Radio: a plain text file, one setting per line,
 * saved as Download/CarPi-Settings.cfg. Holds every app setting plus the Fan & power
 * settings from carpi.conf (read and written with root).
 */
object SettingsFile {
    const val NAME = "CarPi-Settings.cfg"

    /** Builds the file's text. Call off the main thread (reads carpi.conf with root). */
    fun exportText(ctx: Context): String = buildString {
        append("# CarPi settings - plain text, one setting per line.\n")
        append("# App settings: type.key=value  (i number, l long number, f decimal, b 1/0, s text, set items split by |)\n")
        append("# Fan & power settings (carpi.conf, needs root): conf.KEY=value\n")
        append("version=1\n")
        val conf = CarConf.load()
        if (conf.exists) for ((k, v) in conf.values.toSortedMap()) append("conf.$k=$v\n")
        // Start-up apps: the boot receivers CarPi switched off (root). "boot.apps=1" marks
        // that the list is in the file, even when it is empty.
        append("# Start-up apps switched off (needs root): boot.off=package/receiver\n")
        append("boot.apps=1\n")
        for (s in BootApps.readRecord().sorted()) append("boot.off=$s\n")
        for ((k, v) in Prefs(ctx).all().toSortedMap()) {
            when (v) {
                is Int -> append("i.$k=$v\n")
                is Long -> append("l.$k=$v\n")
                is Float -> append("f.$k=$v\n")
                is Boolean -> append("b.$k=${if (v) 1 else 0}\n")
                is String -> append("s.$k=${esc(v)}\n")
                is Set<*> -> append("set.$k=${v.joinToString("|") { esc(it.toString()).replace("|", "\\p") }}\n")
            }
        }
    }

    /** Writes Download/CarPi-Settings.cfg (overwrites the copy this app saved before). Returns the file name. */
    fun save(ctx: Context, text: String): String {
        val resolver = ctx.contentResolver
        val coll = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        var uri: Uri? = null
        resolver.query(coll, arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(NAME, Environment.DIRECTORY_DOWNLOADS + "/"), null)?.use { c ->
            if (c.moveToFirst()) uri = Uri.withAppendedPath(coll, c.getLong(0).toString())
        }
        if (uri == null) {
            uri = resolver.insert(coll, ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            })
        }
        val u = uri ?: throw IllegalStateException("could not create the file")
        resolver.openOutputStream(u, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        var name = NAME
        resolver.query(u, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) name = c.getString(0)
        }
        return name
    }

    class Result(val count: Int, val confError: String?)

    /** Applies a settings file. Call off the main thread (writes carpi.conf with root). */
    fun importText(ctx: Context, text: String): Result {
        var n = 0
        val ed = Prefs(ctx).edit()
        val conf = mutableMapOf<String, Int>()
        var bootApps = false
        var storageClean = false
        val bootOff = mutableSetOf<String>()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val eq = line.indexOf('=')
            if (eq < 0) continue
            val left = line.substring(0, eq).trim()
            val value = line.substring(eq + 1)
            val type = left.substringBefore('.', "")
            val key = left.substringAfter('.', "")
            if (key.isEmpty()) continue
            try {
                when (type) {
                    "conf" -> value.trim().toIntOrNull()?.let { conf[key] = it }
                    "boot" -> when (key) {
                        "apps" -> bootApps = true
                        "off" -> value.trim().takeIf { '/' in it }?.let { bootOff += it }
                    }
                    "i" -> { ed.putInt(key, value.trim().toInt()); n++ }
                    "l" -> { ed.putLong(key, value.trim().toLong()); n++ }
                    "f" -> { ed.putFloat(key, value.trim().toFloat()); n++ }
                    "b" -> { ed.putBoolean(key, value.trim() == "1"); n++ }
                    "s" -> { ed.putString(key, unesc(value)); n++; if (key == StorageClean.KEY) storageClean = true }
                    "set" -> {
                        val items = if (value.isEmpty()) emptySet()
                            else value.split('|').map { unesc(it.replace("\\p", "|")) }.toSet()
                        ed.putStringSet(key, items); n++
                    }
                }
            } catch (_: NumberFormatException) { /* skip a bad line */ }
        }
        ed.commit()
        var confError: String? = null
        if (conf.isNotEmpty()) {
            val merged = CarConf.load().values.toMutableMap().apply { putAll(conf.filterKeys { it in this }) }
            confError = CarConf.save(merged)
            if (confError == null) n += conf.size
        }
        if (storageClean) StorageClean.applySaved(Prefs(ctx))
        // Only when the file has the list (older files leave Start-up apps as they are).
        if (bootApps) n += BootApps.applyImported(ctx, bootOff)
        return Result(n, confError)
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n")
    private fun unesc(s: String) = buildString {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) { 'n' -> append('\n'); '\\' -> append('\\'); else -> { append(c); append(s[i + 1]) } }
                i += 2
            } else { append(c); i++ }
        }
    }
}
