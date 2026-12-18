package io.github.carrisma1978.carpi

import android.util.Log
import java.io.BufferedWriter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Runs shell commands as root through Magisk's `su`.
 *
 * One root shell is kept open and reused, so Magisk asks (and shows its "granted" toast)
 * only once, not on every call. Commands are written to the shell's stdin, so redirects,
 * pipes and here-documents inside them run as root.
 * Blocking: never call from the main thread. Calls are serialised.
 */
object Root {
    private const val TAG = "CarPiRoot"
    private const val EOF = "\u0000EOF"

    data class Result(val code: Int, val out: String, val err: String) {
        val ok get() = code == 0
    }

    private var process: Process? = null
    private var stdin: BufferedWriter? = null
    private var stdout = LinkedBlockingQueue<String>()
    private val stderr = StringBuilder()
    private var counter = 0

    /**
     * Runs the commands in the shared root shell.
     * code: the last command's exit status; -1 if su is missing or denied; -2 on timeout.
     */
    @Synchronized
    fun run(vararg commands: String, timeoutMs: Long = 10_000): Result {
        if (!ensureShell()) return Result(-1, "", "su not available or denied")
        val marker = "__CARPI_END_${++counter}__"
        synchronized(stderr) { stderr.setLength(0) }
        try {
            val w = stdin!!
            for (c in commands) w.write(c + "\n")
            w.write("printf '\\n$marker %s\\n' \"\$?\"\n")
            w.flush()
        } catch (e: Exception) {
            Log.w(TAG, "root shell closed: ${e.message}")
            close()
            return Result(-1, "", "root shell closed (denied?)")
        }

        val out = StringBuilder()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = deadline - System.currentTimeMillis()
            val line = if (left > 0) stdout.poll(left, TimeUnit.MILLISECONDS) else null
            when {
                line == null -> {
                    Log.w(TAG, "timed out: ${commands.firstOrNull()}")
                    close()   // the shell is in an unknown state: start a fresh one next time
                    return Result(-2, out.toString().trimEnd(), "timed out")
                }
                line == EOF -> {
                    close()
                    return Result(-1, out.toString().trimEnd(), "root shell ended (denied?)")
                }
                line.startsWith(marker) -> {
                    val code = line.substringAfter(' ').trim().toIntOrNull() ?: -1
                    Thread.sleep(5)   // let stderr catch up
                    val err = synchronized(stderr) { stderr.toString().trimEnd() }
                    val result = Result(code, out.toString().trimEnd(), err)
                    if (!result.ok) Log.w(TAG, "exit $code: $err")
                    return result
                }
                else -> out.append(line).append('\n')
            }
        }
    }

    /** True if `su` gives uid 0. The first call makes Magisk ask for permission on the Pi. */
    fun isAvailable(): Boolean = run("id -u", timeoutMs = 20_000).let { it.ok && it.out.trim() == "0" }

    private fun ensureShell(): Boolean {
        val p = process
        if (p != null && p.isAlive) return true
        close()
        return try {
            val np = ProcessBuilder("su").start()
            val queue = LinkedBlockingQueue<String>()
            thread(isDaemon = true, name = "root-out") {
                try { np.inputStream.bufferedReader().forEachLine { queue.put(it) } } catch (_: Exception) {}
                queue.put(EOF)
            }
            thread(isDaemon = true, name = "root-err") {
                try {
                    np.errorStream.bufferedReader().forEachLine { synchronized(stderr) { stderr.append(it).append('\n') } }
                } catch (_: Exception) {}
            }
            process = np
            stdin = np.outputStream.bufferedWriter()
            stdout = queue
            true
        } catch (e: Exception) {
            Log.w(TAG, "su not available: ${e.message}")
            false
        }
    }

    private fun close() {
        try { stdin?.close() } catch (_: Exception) {}
        process?.destroy()
        process = null
        stdin = null
    }
}
