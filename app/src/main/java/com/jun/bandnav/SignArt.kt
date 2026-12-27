package com.jun.bandnav

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface

/**
 * Biển và camera cần hiện lên màn hình band lúc này. [cam]: đang ở đường có camera phạt nguội.
 * [camM]: còn bao nhiêu mét tới nút có camera sắp tới, null nếu chưa gần nút nào.
 */
data class BandSigns(val limit: SpeedLimit?, val cam: Boolean, val camM: Int? = null)

/** Hình biển tốc độ và camera, dùng chung cho màn hình band và app. */
object SignArt {
    private const val RED = 0xFFE0201B.toInt()
    private const val AMBER = 0xFFFFB020.toInt()
    private const val INK = 0xFF1A1205.toInt()

    fun speed(c: Canvas, cx: Float, cy: Float, r: Float, l: SpeedLimit) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFFFFFFFF.toInt()
        c.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.26f; p.color = RED
        c.drawCircle(cx, cy, r * 0.83f, p)
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER
            textSize = r * (if (l.kmh >= 100) 0.62f else 0.82f); color = 0xFF111111.toInt()
        }
        c.drawText(l.kmh.toString(), cx, cy - (t.ascent() + t.descent()) / 2, t)
    }

    /** Hình camera, kèm số mét bên dưới khi sắp tới nút (khung nới rộng ra quanh hình, hình giữ nguyên chỗ). */
    fun camera(c: Canvas, x: Float, y: Float, size: Float, meters: Int?) {
        if (meters != null) {
            val cx = x + size / 2
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AMBER }
            c.drawRoundRect(RectF(cx - TAG_W / 2, y - 3f, cx + TAG_W / 2, y + size + TAG_H), 22f, 22f, p)
            p.apply { color = INK; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER; textSize = 25f }
            c.drawText("${meters}m", cx, y + size + 23f, p)
        }
        camera(c, x, y, size)
    }

    /** Bề ngang khung có số mét, và phần thêm dưới hình camera. */
    const val TAG_W = 82f
    const val TAG_H = 35f

    fun camera(c: Canvas, x: Float, y: Float, size: Float) {
        val u = size / 32f
        c.save(); c.translate(x, y); c.scale(u, u)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AMBER }
        c.drawRoundRect(RectF(0f, 0f, 32f, 32f), 9f, 9f, p)
        p.color = INK; p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
        c.drawPath(Path().apply {
            moveTo(7f, 12.5f); lineTo(10f, 7.5f); lineTo(24.5f, 15f); lineTo(21.5f, 20.5f); close()
            moveTo(14f, 17.5f); lineTo(11.5f, 22.5f); lineTo(7f, 22.5f)
            moveTo(7f, 19.5f); lineTo(7f, 25.5f)
        }, p)
        p.style = Paint.Style.FILL
        c.drawCircle(20.3f, 15.7f, 1.5f, p)
        c.restore()
    }

    fun speedBitmap(px: Int, l: SpeedLimit): Bitmap =
        Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { speed(Canvas(it), px / 2f, px / 2f, px / 2f, l) }

    fun cameraBitmap(px: Int): Bitmap =
        Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { camera(Canvas(it), 0f, 0f, px.toFloat()) }
}
