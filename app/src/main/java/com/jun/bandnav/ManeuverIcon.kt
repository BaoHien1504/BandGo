package com.jun.bandnav

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.cos
import kotlin.math.sin

/**
 * Biểu tượng chỉ dẫn (mũi tên kiểu biển báo), cỡ [size]. Phần nhìn thấy được luôn nằm chính giữa (cx, cy).
 * Dùng cho màn hình khi ngã rẽ còn xa và cho ô "Sau đó".
 */
object ManeuverIcon {

    /** Độ lệch của hình so với tâm khung vẽ, theo tỉ lệ cỡ hình; tính một lần cho mỗi loại. */
    private val offsets = java.util.concurrent.ConcurrentHashMap<String, Pair<Float, Float>>()

    private fun offset(maneuver: String): Pair<Float, Float> = offsets.getOrPut(maneuver) {
        val n = 120
        val b = android.graphics.Bitmap.createBitmap(n * 2, n * 2, android.graphics.Bitmap.Config.ARGB_8888)
        drawRaw(Canvas(b), maneuver, n.toFloat(), n.toFloat(), n.toFloat(), 0xFFFFFFFF.toInt(), null, null)
        val px = IntArray(n * 2 * n * 2)
        b.getPixels(px, 0, n * 2, 0, 0, n * 2, n * 2)
        b.recycle()
        var x0 = n * 2; var x1 = -1; var y0 = n * 2; var y1 = -1
        for (y in 0 until n * 2) for (x in 0 until n * 2) if ((px[y * n * 2 + x] ushr 24) > 60) {
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        if (x1 < 0) 0f to 0f else ((x0 + x1 + 1) / 2f - n) / n to ((y0 + y1 + 1) / 2f - n) / n
    }

    fun draw(c: Canvas, maneuver: String, cx: Float, cy: Float, size: Float, color: Int, exitNo: Int? = null, bg: Int? = null) {
        val (ox, oy) = offset(maneuver)
        drawRaw(c, maneuver, cx - ox * size, cy - oy * size, size, color, exitNo, bg)
    }

    private fun drawRaw(c: Canvas, maneuver: String, cx: Float, cy: Float, size: Float, color: Int, exitNo: Int?, bg: Int?) {
        val w = size * 0.13f
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = w
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = color }
        val r = size / 2f
        val baseY = cy + r * 0.85f
        val jY = cy + r * 0.05f

        fun head(x: Float, y: Float, angRad: Double) {
            // angRad: hướng mũi tên (0 = lên trên, chiều kim đồng hồ)
            val hl = size * 0.24f
            val dx = sin(angRad).toFloat()
            val dy = -cos(angRad).toFloat()
            val px = -dy
            val py = dx
            val tipX = x + dx * hl * 0.55f
            val tipY = y + dy * hl * 0.55f
            val p = Path().apply {
                moveTo(tipX, tipY)
                lineTo(x - dx * hl * 0.45f + px * hl * 0.55f, y - dy * hl * 0.45f + py * hl * 0.55f)
                lineTo(x - dx * hl * 0.45f - px * hl * 0.55f, y - dy * hl * 0.45f - py * hl * 0.55f)
                close()
            }
            c.drawPath(p, fill)
        }

        fun turn(angleDeg: Double, len: Float = r * 0.75f, startY: Float = jY) {
            val a = Math.toRadians(angleDeg)
            val ex = cx + sin(a).toFloat() * len
            val ey = startY - cos(a).toFloat() * len
            val back = size * 0.12f
            val sx = ex - sin(a).toFloat() * back
            val sy = ey + cos(a).toFloat() * back
            val path = Path().apply { moveTo(cx, baseY); lineTo(cx, startY); lineTo(sx, sy) }
            c.drawPath(path, stroke)
            head(sx, sy, a)
        }

        when (maneuver) {
            Maneuver.UTURN -> {
                val rr = r * 0.32f
                val left = cx + rr
                val path = Path().apply {
                    moveTo(left, baseY)
                    lineTo(left, cy - r * 0.2f)
                    arcTo(RectF(left - 2 * rr, cy - r * 0.2f - rr, left, cy - r * 0.2f + rr), 0f, -180f)
                    lineTo(left - 2 * rr, cy + r * 0.25f)
                }
                c.drawPath(path, stroke)
                head(left - 2 * rr, cy + r * 0.32f, Math.PI)
            }
            Maneuver.ROUNDABOUT -> {
                val rr = r * 0.34f
                val ring = Paint(stroke).apply { strokeWidth = w * 0.8f }
                c.drawCircle(cx, cy - r * 0.05f, rr, ring)
                c.drawLine(cx, baseY, cx, cy - r * 0.05f + rr, stroke)
                // lối ra chéo lên bên phải
                val a = Math.toRadians(45.0)
                val sx0 = cx + sin(a).toFloat() * rr
                val sy0 = cy - r * 0.05f - cos(a).toFloat() * rr
                val ex = cx + sin(a).toFloat() * r * 0.78f
                val ey = cy - r * 0.05f - cos(a).toFloat() * r * 0.78f
                c.drawLine(sx0, sy0, ex, ey, stroke)
                head(ex, ey, a)
                if (exitNo != null) {
                    val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.color = color; textSize = rr * 1.1f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
                    }
                    c.drawText(exitNo.toString(), cx, cy - r * 0.05f + rr * 0.4f, t)
                }
            }
            Maneuver.ARRIVE -> {
                // Ghim điểm đến
                val pr = r * 0.36f
                val pcy = cy - r * 0.22f
                val pin = Path().apply {
                    addCircle(cx, pcy, pr, Path.Direction.CW)
                    moveTo(cx - pr * 0.85f, pcy + pr * 0.5f)
                    lineTo(cx, cy + r * 0.75f)
                    lineTo(cx + pr * 0.85f, pcy + pr * 0.5f)
                    close()
                }
                c.drawPath(pin, fill)
                // Lỗ ghim: màu ngược với màu vẽ (ô "Sau đó" vẽ trắng trên nền đen)
                val light = (color and 0xFF) > 0x80
                val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = bg ?: if (light) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
                c.drawCircle(cx, pcy, pr * 0.42f, hole)
            }
            Maneuver.MERGE -> {
                c.drawLine(cx, baseY, cx, cy - r * 0.55f, stroke)
                head(cx, cy - r * 0.55f, 0.0)
                val thin = Paint(stroke).apply { strokeWidth = w * 0.7f }
                val p = Path().apply {
                    moveTo(cx - r * 0.6f, baseY)
                    quadTo(cx - r * 0.55f, cy + r * 0.05f, cx - w * 0.4f, cy - r * 0.15f)
                }
                c.drawPath(p, thin)
            }
            Maneuver.KEEP_LEFT, Maneuver.KEEP_RIGHT -> {
                val sgn = if (maneuver == Maneuver.KEEP_LEFT) -1f else 1f
                // nhánh còn lại (mờ hơn)
                val other = Paint(stroke).apply { alpha = 90 }
                c.drawLine(cx, jY, cx - sgn * r * 0.45f, cy - r * 0.7f, other)
                turn(sgn * 28.0, r * 0.78f)
            }
            Maneuver.RAMP_LEFT, Maneuver.RAMP_RIGHT -> {
                val sgn = if (maneuver == Maneuver.RAMP_LEFT) -1f else 1f
                val other = Paint(stroke).apply { alpha = 90 }
                c.drawLine(cx, baseY, cx, cy - r * 0.8f, other)
                turn(sgn * 40.0, r * 0.75f, cy + r * 0.2f)
            }
            Maneuver.FERRY -> {
                turn(0.0, r * 0.7f, cy + r * 0.15f)
                val wave = Paint(stroke).apply { strokeWidth = w * 0.5f }
                for (k in 0..1) {
                    val y = baseY - k * w * 1.1f
                    val p = Path().apply {
                        moveTo(cx - r * 0.7f, y)
                        quadTo(cx - r * 0.52f, y - w * 0.8f, cx - r * 0.35f, y)
                        quadTo(cx - r * 0.18f, y + w * 0.8f, cx, y)
                        quadTo(cx + r * 0.18f, y - w * 0.8f, cx + r * 0.35f, y)
                        quadTo(cx + r * 0.52f, y + w * 0.8f, cx + r * 0.7f, y)
                    }
                    c.drawPath(p, wave)
                }
            }
            else -> turn(Maneuver.angle(maneuver) ?: 0.0, if (maneuver == Maneuver.STRAIGHT || maneuver == Maneuver.UNKNOWN) r * 0.9f else r * 0.75f)
        }
    }
}
