package io.github.carrisma1978.carpi.startup

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import java.io.File
import java.util.zip.ZipFile
import kotlin.concurrent.thread

/**
 * Plays a bootanimation.zip in the app: each part in turn (a part that loops until start-up
 * ends plays for a few seconds here), then starts again. Frames are decoded one at a time
 * on a background thread, scaled down to the view.
 */
class BootAnimView(context: Context) : View(context) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val border = Paint().apply {
        style = Paint.Style.STROKE; color = Color.rgb(120, 120, 120)
        strokeWidth = 2 * context.resources.displayMetrics.density
    }
    private val textPaint =Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.GRAY; textAlign = Paint.Align.CENTER }
    @Volatile private var frame: Bitmap? = null
    @Volatile private var message = ""
    @Volatile private var run = 0
    @Volatile private var animW = 1
    @Volatile private var animH = 1
    private var file: File? = null

    /** Plays [f] (null = shows [note] instead). */
    fun play(f: File?, note: String = "No preview") {
        stop()
        file = f
        message = if (f == null) note else ""
        frame = null
        invalidate()
        if (f != null && isAttachedToWindow) start(f)
    }

    fun stop() { run++ }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); file?.let { start(it) } }
    override fun onDetachedFromWindow() { stop(); super.onDetachedFromWindow() }

    private fun start(f: File) {
        val me = ++run
        thread(isDaemon = true, name = "bootanim-preview") {
            try {
                ZipFile(f).use { zip ->
                    val desc = BootAnimation.readDesc(zip) ?: run { message = "Not a boot animation"; postInvalidate(); return@thread }
                    animW = desc.width; animH = desc.height
                    val frameMs = (1000L / desc.fps.coerceIn(1, 60)).coerceAtLeast(16)
                    val parts = desc.parts.map { it to BootAnimation.frames(zip, it.folder) }
                    val sample = sampleSize(desc.width)
                    while (run == me) {
                        for ((part, frames) in parts) {
                            if (frames.isEmpty()) continue
                            val loopUntil = if (part.count == 0) SystemClock.uptimeMillis() + LOOP_PART_MS else Long.MAX_VALUE
                            var plays = 0
                            while (run == me && (if (part.count == 0) SystemClock.uptimeMillis() < loopUntil else plays < part.count)) {
                                for (e in frames) {
                                    if (run != me) return@thread
                                    val t = SystemClock.uptimeMillis()
                                    val bmp = zip.getInputStream(e).use {
                                        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                                    }
                                    if (bmp != null) { frame = bmp; postInvalidate() }
                                    val left = frameMs - (SystemClock.uptimeMillis() - t)
                                    if (left > 0) Thread.sleep(left)
                                }
                                plays++
                            }
                            if (run == me && part.pause > 0) Thread.sleep(part.pause * frameMs)
                        }
                        if (run == me) Thread.sleep(1000)   // a short gap, then from the start again
                    }
                }
            } catch (e: Exception) {
                if (run == me) { message = "Can't preview: ${e.message}"; postInvalidate() }
            }
        }
    }

    /** Decode at about the size it is drawn (no bigger than needed). */
    private fun sampleSize(animWidth: Int): Int {
        val dm = resources.displayMetrics
        val target = (animWidth.toLong() * width.coerceAtLeast(300) / maxOf(dm.widthPixels, dm.heightPixels)).toInt()
            .coerceAtLeast(150)
        var s = 1
        while (animWidth / (s * 2) >= target) s *= 2
        return s
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        val b = frame
        if (b != null) {
            // The view stands for the whole screen: the animation is drawn at its own size,
            // centred, as Android's player does (a bigger one is cut off at the edges).
            val dm = resources.displayMetrics
            val screenW = maxOf(dm.widthPixels, dm.heightPixels)
            val scale = width.toFloat() / screenW
            val w = animW * scale; val h = animH * scale
            val l = (width - w) / 2; val t = (height - h) / 2
            canvas.drawBitmap(b, Rect(0, 0, b.width, b.height), RectF(l, t, l + w, t + h), paint)
        } else if (message.isNotEmpty()) {
            textPaint.textSize = height / 10f
            canvas.drawText(message, width / 2f, height / 2f, textPaint)
        }
        // Border: the edges of the screen.
        val half = border.strokeWidth / 2
        canvas.drawRect(half, half, width - half, height - half, border)
    }

    private companion object {
        const val LOOP_PART_MS = 4000L
    }
}
