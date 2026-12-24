package io.github.carrisma1978.carpi.startup

import android.content.Context
import android.util.Log
import io.github.carrisma1978.carpi.Root
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * The boot animation, changed without touching the system partition: CarPi writes a small
 * Magisk module (/data/adb/modules/carpi_bootanim) holding the chosen bootanimation.zip.
 * Magisk lays it over /system/product/media/bootanimation.zip (= /product/media) at start-up,
 * so a new choice shows from the next start-up. "LineageOS (default)" marks the module for
 * removal: Magisk deletes it at the next start-up and the original shows again.
 *
 * Android only plays a zip whose files are stored uncompressed, with a desc.txt
 * ("width height fps", then one line per part). Chosen files are checked, and repacked
 * uncompressed if needed.
 */
object BootAnimation {
    private const val TAG = "CarPiBootAnim"
    const val MODULE = "/data/adb/modules/carpi_bootanim"
    private const val MEDIA = "$MODULE/system/product/media"
    private const val SYSTEM_FILE = "/product/media/bootanimation.zip"
    /** Name of the choice, kept in the module (the module is the one source of truth). */
    private const val CHOICE = "$MODULE/carpi_choice"
    /** Written by carpihat_ign.sh: md5 of the animation this start-up used, once it has let go of the file. */
    private const val SHOWN = "/dev/carpi_bootanim_md5"
    const val MAX_BYTES = 100L * 1024 * 1024
    /** Folder in the Pi's internal storage where "Choose a file…" opens. */
    const val FOLDER = "boot-animations"

    /** A boot animation that can be chosen: LineageOS's own, one built into CarPi, or your file. */
    data class Choice(val id: String, val name: String)

    val DEFAULT = Choice("default", "LineageOS (default)")

    /** Built-in animations (assets/bootanim/<id>.zip). */
    val BUILT_IN: List<Choice> = listOf()

    private fun dir(ctx: Context) = File(ctx.filesDir, "bootanim").apply { mkdirs() }
    /** A copy of LineageOS's own animation, for the preview and Play on screen. */
    fun lineageCopy(ctx: Context) = File(dir(ctx), "lineageos.zip")
    fun customFile(ctx: Context) = File(dir(ctx), "custom.zip")
    private fun customNameFile(ctx: Context) = File(dir(ctx), "custom_name.txt")
    fun customName(ctx: Context): String? =
        customNameFile(ctx).takeIf { it.exists() && customFile(ctx).exists() }?.readText()?.trim()

    /** The zip file for a choice (built-ins are copied out of the APK on first use). */
    fun fileFor(ctx: Context, c: Choice): File? = when {
        c.id == DEFAULT.id -> lineageCopy(ctx).takeIf { it.exists() }
        c.id == "file" -> customFile(ctx).takeIf { it.exists() }
        else -> File(dir(ctx), "${c.id}.zip").also { f ->
            if (!f.exists()) ctx.assets.open("bootanim/${c.id}.zip").use { i -> f.outputStream().use { i.copyTo(it) } }
        }
    }

    fun choices(ctx: Context): List<Choice> =
        listOf(DEFAULT) + BUILT_IN + listOfNotNull(customName(ctx)?.let { Choice("file", "Your file: $it") })

    data class State(val chosen: Choice, val inUse: Boolean)

    /**
     * What is chosen, and whether it is the one Android plays now (it changes at start-up).
     * Also keeps a copy of LineageOS's animation while it is the one in place. Blocking (root).
     */
    fun state(ctx: Context): State {
        val r = Root.run(
            "if [ -d $MODULE ] && [ ! -f $MODULE/remove ]; then cat $CHOICE; else echo default; fi",
            // Is anything laid over /product/media now (Magisk's mount, seen from init's namespace)?
            "nsenter -t 1 -m -- cat /proc/mounts | grep -qE ' /(system/)?product/media(/bootanimation.zip)? ' && echo mounted || echo plain",
            "md5sum $SYSTEM_FILE | cut -d' ' -f1",
            "md5sum $MEDIA/bootanimation.zip 2>/dev/null | cut -d' ' -f1 | grep . || echo",
            "cat $SHOWN 2>/dev/null || echo",
        )
        Root.run("[ -d /sdcard/$FOLDER ] || mkdir -p /sdcard/$FOLDER")   // where "Choose a file…" opens
        val lines = r.out.lines().map { it.trim() }
        val id = lines.getOrNull(0).orEmpty().ifEmpty { "default" }
        val mounted = lines.getOrNull(1) == "mounted"
        val systemMd5 = lines.getOrNull(2).orEmpty()
        val moduleMd5 = lines.getOrNull(3).orEmpty()
        // What this start-up showed: noted by the script when it unmounted the file, or still mounted.
        val shownMd5 = lines.getOrNull(4).orEmpty().ifEmpty { if (mounted) systemMd5 else "" }
        // Nothing laid over it: the file in place is LineageOS's own. Keep a copy for previews.
        val copy = lineageCopy(ctx)
        if (!copy.exists() && !mounted && systemMd5.isNotEmpty()) {
            val tmp = File(copy.path + ".tmp")
            val uid = ctx.applicationInfo.uid
            Root.run("cp $SYSTEM_FILE ${tmp.path}", "chmod 644 ${tmp.path}", "chown $uid:$uid ${tmp.path}")
            if (tmp.length() > 0) tmp.renameTo(copy)
        }
        val chosen = choices(ctx).firstOrNull { it.id == id } ?: DEFAULT
        val inUse = if (chosen.id == DEFAULT.id) shownMd5.isEmpty() else moduleMd5.isNotEmpty() && moduleMd5 == shownMd5
        return State(chosen, inUse)
    }

    /** Uses [c] from the next start-up. Returns null when done, or an error message. Blocking (root). */
    fun apply(ctx: Context, c: Choice): String? {
        if (c.id == DEFAULT.id) {
            val r = Root.run("[ -d $MODULE ] && touch $MODULE/remove; echo default > $CHOICE 2>/dev/null; true")
            Log.i(TAG, "LineageOS animation from the next start-up")
            return if (r.ok) null else r.err.ifEmpty { "root refused" }
        }
        val src = fileFor(ctx, c) ?: return "file not found"
        val prop = "id=carpi_bootanim\\nname=CarPi boot animation\\nversion=1\\nversionCode=1\\n" +
            "author=CarPi\\ndescription=Boot animation chosen in the CarPi app (Boot page).\\n"
        val r = Root.run(
            "mkdir -p $MEDIA",
            "rm -f $MODULE/remove $MODULE/disable",
            "printf '$prop' > $MODULE/module.prop",
            "cp '${src.path}' $MEDIA/bootanimation.zip.tmp && mv $MEDIA/bootanimation.zip.tmp $MEDIA/bootanimation.zip",
            // Only the one file: LineageOS's own bootanimation-dark.zip link already points to
            // bootanimation.zip. (A link here made Magisk rebuild the whole media folder,
            // with a mount for every system sound.)
            "rm -f $MEDIA/bootanimation-dark.zip",
            "echo '${c.id}' > $CHOICE",
            "chmod 755 $MODULE $MODULE/system $MODULE/system/product $MEDIA",
            "chmod 644 $MEDIA/bootanimation.zip $MODULE/module.prop",
            "chcon -R u:object_r:system_file:s0 $MODULE/system",
            "[ -s $MEDIA/bootanimation.zip ]",
            timeoutMs = 60_000,
        )
        Log.i(TAG, "${c.name} from the next start-up: ${if (r.ok) "ok" else r.err}")
        return if (r.ok) null else r.err.ifEmpty { "could not write the Magisk module" }
    }

    /**
     * Shows [file] full screen with Android's own boot animation player for [seconds], then
     * puts everything back. The file is laid over the real one only for this run. Blocking (root).
     */
    fun playOnScreen(file: File, seconds: Int = 10): String? {
        val tmp = "/data/local/tmp/carpi_bootanim_preview.zip"
        // Runs in init's mount namespace (nsenter), so the boot animation service sees it.
        val ns = "nsenter -t 1 -m --"
        val r = Root.run(
            "cp '${file.path}' $tmp && chmod 644 $tmp && chcon u:object_r:system_file:s0 $tmp",
            "$ns mount -o bind $tmp $SYSTEM_FILE",
            "setprop service.bootanim.exit 0",
            "setprop service.bootanim.progress 0",
            "setprop ctl.start bootanim",
            // Finished in the background, so it ends even if CarPi is closed meanwhile.
            "(sleep $seconds; setprop service.bootanim.exit 1; sleep 2; setprop ctl.stop bootanim; " +
                "$ns umount $SYSTEM_FILE; rm -f $tmp) </dev/null >/dev/null 2>&1 &",
            timeoutMs = 30_000,
        )
        Log.i(TAG, "play on screen ${file.name}: ${if (r.ok) "started" else r.err}")
        return if (r.ok) null else r.err.ifEmpty { "could not start it" }
    }

    // ----- checking a chosen file -----

    data class Desc(val width: Int, val height: Int, val fps: Int, val parts: List<Part>)
    /** One desc.txt part: [count] plays (0 = until start-up ends), [pause] frames after, its folder. */
    data class Part(val count: Int, val pause: Int, val folder: String)

    fun readDesc(zip: ZipFile): Desc? {
        val e = zip.getEntry("desc.txt") ?: return null
        val lines = zip.getInputStream(e).bufferedReader().readLines().map { it.trim() }.filter { it.isNotEmpty() }
        val head = lines.firstOrNull()?.split(Regex("\\s+")) ?: return null
        val w = head.getOrNull(0)?.toIntOrNull() ?: return null
        val h = head.getOrNull(1)?.toIntOrNull() ?: return null
        val fps = head.getOrNull(2)?.toIntOrNull() ?: return null
        val parts = lines.drop(1).mapNotNull { l ->
            val p = l.split(Regex("\\s+"))
            if (p.size < 4 || p[0] !in setOf("p", "c", "f")) return@mapNotNull null
            Part(p[1].toIntOrNull() ?: return@mapNotNull null, p[2].toIntOrNull() ?: 0, p[3])
        }
        return Desc(w, h, fps, parts)
    }

    /** The image files of a part, in order. */
    fun frames(zip: ZipFile, folder: String): List<ZipEntry> = zip.entries().toList()
        .filter { !it.isDirectory && it.name.startsWith("$folder/") &&
            it.name.substringAfterLast('.').lowercase() in setOf("png", "jpg", "jpeg", "webp") }
        .sortedBy { it.name }

    /**
     * Checks [src] and makes [dest]: an uncompressed copy Android can play.
     * Returns null when it is fine, or what is wrong with it.
     */
    fun prepare(src: File, dest: File): String? {
        val desc: Desc
        try {
            ZipFile(src).use { zip ->
                desc = readDesc(zip) ?: return "it has no desc.txt, so it isn't a boot animation"
                if (desc.parts.isEmpty()) return "its desc.txt lists no parts"
                val missing = desc.parts.firstOrNull { frames(zip, it.folder).isEmpty() }
                if (missing != null) return "the folder \"${missing.folder}\" has no pictures"
                val stored = zip.entries().toList().all { it.method == ZipEntry.STORED }
                if (stored) { src.copyTo(dest, overwrite = true); return null }
                // Repack it uncompressed (Android can't play compressed ones).
                ZipOutputStream(dest.outputStream().buffered()).use { out ->
                    for (e in zip.entries()) {
                        if (e.name.startsWith("__MACOSX/")) continue
                        val bytes = if (e.isDirectory) ByteArray(0) else zip.getInputStream(e).readBytes()
                        val n = ZipEntry(e.name).apply {
                            method = ZipEntry.STORED
                            size = bytes.size.toLong(); compressedSize = size
                            crc = CRC32().apply { update(bytes) }.value
                        }
                        out.putNextEntry(n); out.write(bytes); out.closeEntry()
                    }
                }
                Log.i(TAG, "repacked ${src.name} uncompressed")
            }
        } catch (e: Exception) {
            return "it isn't a zip file that can be read (${e.message})"
        }
        return null
    }

    /** Keeps [src] (already checked) as "your file", named [name]. */
    fun keepCustom(ctx: Context, prepared: File, name: String) {
        prepared.copyTo(customFile(ctx), overwrite = true)
        customNameFile(ctx).writeText(name)
    }
}
