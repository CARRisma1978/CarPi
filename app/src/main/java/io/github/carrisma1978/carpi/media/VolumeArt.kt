package io.github.carrisma1978.carpi.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface

/** Draws the volume icons (on a 90 × 90 grid) and the speaker the slider shares with them. */
object VolumeArt {
    enum class Icon { SPEAKER, RING, TILE, NUMBER }

    /** Unlit blocks, and the unfilled part of the ring and bar. */
    val OFF = Color.parseColor("#3A4057")
    val MUTED = Color.parseColor("#8A8A8A")
    private val NAVY = Color.parseColor("#0B1020")
    private const val PX = 180

    /** Navy, as see-through as the Background setting (0–100 %) says. */
    fun navy(opacity: Int) = Color.argb(opacity.coerceIn(0, 100) * 255 / 100,
        Color.red(NAVY), Color.green(NAVY), Color.blue(NAVY))

    fun icon(kind: Icon, level: Int, max: Int, silent: Boolean, barColor: Int, opacity: Int): Bitmap {
        val bmp = Bitmap.createBitmap(PX, PX, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(PX / 90f, PX / 90f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val part = level / max.toFloat()
        val color = if (silent) MUTED else barColor
        val shape = Path().apply { addRoundRect(RectF(0f, 0f, 90f, 90f), 20f, 20f, Path.Direction.CW) }
        p.color = navy(opacity)
        c.drawPath(shape, p)
        val wave = if (silent) 0f else part
        when (kind) {
            Icon.SPEAKER -> speaker(c, 44f, 45f, 2.7f, wave)
            Icon.RING -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = 7f
                p.color = OFF
                c.drawCircle(45f, 45f, 36f, p)
                p.color = color
                p.strokeCap = Paint.Cap.ROUND
                if (level > 0) c.drawArc(RectF(9f, 9f, 81f, 81f), -90f, 360f * part, false, p)
                speaker(c, 44f, 45f, 1.8f, wave)
            }
            Icon.TILE -> {
                p.color = color
                c.save()
                c.clipRect(0f, 90f * (1 - part), 90f, 90f)
                c.drawPath(shape, p)
                c.restore()
                speaker(c, 44f, 45f, 2.5f, wave)
            }
            Icon.NUMBER -> {
                speaker(c, 44f, 24f, 1.35f, wave)
                if (silent) text(c, "Muted", 45f, 62f, 22f) else text(c, "$level", 45f, 65f, 34f)
                p.color = OFF
                c.drawRoundRect(RectF(15f, 73f, 75f, 79f), 3f, 3f, p)
                p.color = color
                if (level > 0) c.drawRoundRect(RectF(15f, 73f, 15f + 60f * part, 79f), 3f, 3f, p)
            }
        }
        return bmp
    }

    /** A speaker centred on [x], [y]: crossed out at 0, otherwise one to three waves. */
    fun speaker(c: Canvas, x: Float, y: Float, scale: Float, part: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            style = Paint.Style.FILL_AND_STROKE
        }
        c.save()
        c.translate(x, y)
        c.scale(scale, scale)
        c.drawPath(Path().apply {
            moveTo(-9f, -3f); lineTo(-5f, -3f); lineTo(0f, -7.5f)
            lineTo(0f, 7.5f); lineTo(-5f, 3f); lineTo(-9f, 3f); close()
        }, p)
        p.style = Paint.Style.STROKE
        if (part <= 0f) {
            c.drawLine(4f, -3f, 10f, 3f, p)
            c.drawLine(10f, -3f, 4f, 3f, p)
        } else {
            // Arcs through (x, ±h) with radius r, bulging to the right.
            fun wave(x0: Float, h: Float, r: Float) {
                val cx = x0 - Math.sqrt((r * r - h * h).toDouble()).toFloat()
                val a = Math.toDegrees(Math.asin((h / r).toDouble())).toFloat()
                c.drawArc(RectF(cx - r, -r, cx + r, r), -a, 2 * a, false, p)
            }
            wave(3.5f, 2.5f, 4f)
            if (part > 0.33f) wave(6.3f, 5f, 8f)
            if (part > 0.66f) wave(9.1f, 7.5f, 12f)
        }
        c.restore()
    }

    fun text(c: Canvas, s: String, x: Float, y: Float, size: Float) {
        c.drawText(s, x, y, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        })
    }
}
