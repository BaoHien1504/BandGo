package com.jun.bandnav

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Bộ màn hình HUD của band (336×480), dùng khi tắt ảnh bản đồ hoặc không có bản đồ. Hai kiểu:
 *   [ARROW]   mũi tên và số mét thật to; tới mốc báo rẽ thì cả nền đổi sang xanh ngọc để liếc qua là biết
 *   [DIAGRAM] số mét ở trên, bên dưới là hình ngã rẽ mẫu với đường cần đi tô sáng
 * Thanh dưới giữ nguyên chỗ như màn hình bản đồ vì giờ hiện tại do script Lua vẽ.
 */
object HudFace {
    const val ARROW = 0
    const val DIAGRAM = 1

    private const val W = NavFace.W
    private const val H = NavFace.H
    private const val TEAL = 0xFF0D5C55.toInt()
    private const val TEAL_DARK = 0xFF074640.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private val BOLD get() = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)

    private fun bg(col: BandColors) = if (col.night) 0xFF000000.toInt() else col.mapBg

    private fun text(size: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.CENTER) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply { if (bold) typeface = BOLD; textSize = size; this.color = color; textAlign = align }

    /** Vẽ một dòng giữa ([cx], [y]), thu nhỏ tới [min] rồi mới cắt bớt. */
    private fun line(c: Canvas, s: String, cx: Float, y: Float, p: TextPaint, min: Float, maxW: Float) {
        while (p.textSize > min && p.measureText(s) > maxW) p.textSize -= 1f
        c.drawText(TextUtils.ellipsize(s, p, maxW, TextUtils.TruncateAt.END).toString(), cx, y, p)
    }

    /**
     * @param near đã tới mốc báo rẽ: nền xanh ngọc
     * @param exitDeg hướng ra so với hướng đang đi (độ, dương = phải), đo trên lộ trình. Vòng xoay mà null thì đoán theo
     *   số lối ra; các kiểu rẽ khác mà null thì dùng mũi tên có sẵn
     * @param shape hình thật của ngã 5 trở lên (kiểu sơ đồ), null thì vẽ hình mẫu
     */
    fun draw(style: Int, g: Guidance, near: Boolean, exitDeg: Double?, clock: String?, col: BandColors, signs: BandSigns?, shape: JunctionShape? = null): Bitmap =
        if (style == DIAGRAM) drawDiagram(g, exitDeg, clock, col, signs, shape) else drawArrow(g, near, exitDeg, clock, col, signs)

    /** Biết hướng ra khỏi vòng xoay: đo trên lộ trình, hoặc lối 1 bên phải, 2 đi thẳng, 3 bên trái (xe chạy ngược chiều kim đồng hồ). */
    private fun ringExit(exit: Int?, exitDeg: Double?): Double? =
        (exitDeg ?: when (exit) { 1 -> 90.0; 2 -> 0.0; 3 -> -90.0; else -> null })?.coerceIn(-135.0, 135.0)

    /** Tên đường; số lối ra đã nằm trong hình vòng xoay thì khỏi lặp lại. */
    private fun street(g: Guidance, exitDeg: Double?): String {
        val full = NavFace.bannerStreet(g)
        val exit = NavFace.exitNo(g)
        return (if (g.maneuver == Maneuver.ROUNDABOUT && exit != null && ringExit(exit, exitDeg) != null) full.substringAfter("Lối ra $exit · ", full) else full).tr()
    }

    private fun drawArrow(g: Guidance, near: Boolean, exitDeg: Double?, clock: String?, col: BandColors, signs: BandSigns?): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = if (near) TEAL else bg(col)
        val ink = if (near) WHITE else col.clock
        val mark = if (near) WHITE else col.big
        c.drawColor(bg)
        val side = signs != null
        val exit = NavFace.exitNo(g)
        arrow(c, g.maneuver, if (side) 126f else W / 2f, 118f, 156f, mark, bg, exit, exitDeg)
        signs?.limit?.let { SignArt.speed(c, 276f, 78f, 34f, it) }
        if (signs?.cam == true) SignArt.camera(c, 245f, if (signs.limit != null) 121f else 47f, 62f, signs.camM)

        distance(c, g, ink, 86f, 288f)
        line(c, street(g, exitDeg), W / 2f, 342f, text(29f, if (near) WHITE else col.dim, bold = true), 21f, W - 36f)

        val then2 = g.thenStreet?.takeIf { it.isNotBlank() }
        if (g.thenManeuver != null && then2 != null) {
            // Có tên đường: ô rộng, chữ "Sau đó" nhỏ ở trên, tên đường ở dưới
            val pill = if (near) TEAL_DARK else col.card
            c.drawRoundRect(RectF(18f, 358f, W - 18f, 424f), 22f, 22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pill })
            thenRow(c, g.thenManeuver, then2.tr(), 391f, mark, pill, if (near) WHITE else col.dim, ink)
        } else g.thenManeuver?.let { m ->
            val pill = if (near) TEAL_DARK else col.card
            val t = text(22f, if (near) WHITE else col.dim, align = Paint.Align.LEFT)
            val then = "Sau đó".tr()
            val adv = t.measureText(then)
            val w = 20f + adv + 14f + 36f + 18f
            val x = (W - w) / 2f
            c.drawRoundRect(RectF(x, 362f, x + w, 412f), 25f, 25f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pill })
            c.drawText(then, x + 20f, 394.5f, t)
            arrow(c, m, x + 20f + adv + 14f + 18f, 387f, 36f, mark, pill, null, null)
        }
        NavFace.drawBottomBar(c, g.eta, clock, col)
        return bmp
    }

    /** Bước sau đó: mũi tên bên trái, "Sau đó" và tên đường hai dòng bên phải, canh giữa quanh [cy]. */
    private fun thenRow(c: Canvas, m: String, street: String, cy: Float, mark: Int, bg: Int, small: Int, ink: Int) {
        arrow(c, m, 54f, cy, 44f, mark, bg, null, null)
        c.drawText("Sau đó".tr(), 88f, cy - 9f, text(17f, small, align = Paint.Align.LEFT))
        line(c, street, 88f, cy + 17f, text(24f, ink, bold = true, align = Paint.Align.LEFT), 19f, W - 88f - 30f)
    }

    private val DIST = Regex("""^([\d.,]+)\s*(\p{L}+)$""")

    /** Số to, đơn vị nhỏ. Chữ khác ("khi ra hầm") hoặc không biết khoảng cách thì hiện nguyên chữ. */
    private fun distance(c: Canvas, g: Guidance, ink: Int, size: Float, y: Float) {
        val s = g.distanceText?.replaceFirstChar { it.uppercase() }?.tr() ?: NavFace.label(g.maneuver).lowercase().replaceFirstChar { it.uppercase() }.tr()
        val m = DIST.find(s)
        if (m == null) { line(c, s, W / 2f, y - 8f, text(48f, ink, bold = true), 28f, W - 36f); return }
        val (n, unit) = m.destructured
        val big = text(size, ink, bold = true, align = Paint.Align.LEFT)
        val small = text(size * 0.52f, ink, bold = true, align = Paint.Align.LEFT)
        while (big.textSize > 50f && big.measureText(n) + 5f + small.measureText(unit) > W - 36f) { big.textSize -= 2f; small.textSize = big.textSize * 0.52f }
        val nw = big.measureText(n)
        val x = (W - nw - 5f - small.measureText(unit)) / 2f
        c.drawText(n, x, y, big)
        c.drawText(unit, x + nw + 5f, y, small)
    }

    /** Đến nơi: ghim, tên điểm đến, hai ô quãng đường và thời gian. */
    fun drawArrival(destName: String?, distText: String?, durText: String?, clock: String?, col: BandColors): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(bg(col))
        arrow(c, Maneuver.ARRIVE, W / 2f, 112f, 150f, col.big, bg(col), null, null)
        line(c, "Đã đến nơi".tr(), W / 2f, 232f, text(38f, col.clock, bold = true), 26f, W - 40f)
        line(c, destName?.takeIf { it.isNotBlank() } ?: "Điểm đến".tr(), W / 2f, 270f, text(25f, col.dim), 19f, W - 40f)
        val cells = listOf(distText?.tr() to "quãng đường".tr(), durText?.tr() to "thời gian".tr()).filter { it.first != null }
        val cw = if (cells.size == 2) 138f else 200f
        var x = (W - cells.size * cw - (cells.size - 1) * 12f) / 2f
        for ((v, label) in cells) {
            c.drawRoundRect(RectF(x, 306f, x + cw, 406f), 22f, 22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col.card })
            line(c, v!!, x + cw / 2, 356f, text(32f, col.big, bold = true), 18f, cw - 12f)
            line(c, label, x + cw / 2, 386f, text(18f, col.dim), 14f, cw - 12f)
            x += cw + 12f
        }
        NavFace.drawBottomBar(c, null, clock, col, rightText = "Sắp trả mặt cũ")
        return bmp
    }

    // ---------------------------------------------------------------- Kiểu sơ đồ ngã rẽ

    private fun drawDiagram(g: Guidance, exitDeg: Double?, clock: String?, col: BandColors, signs: BandSigns?, shape: JunctionShape?): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = bg(col)
        c.drawColor(bg)
        val road = if (col.night) 0xFF24303B.toInt() else 0xFFD5D3CC.toInt()
        // Có dải "Sau đó" ghi tên đường ở dưới: vùng vẽ ngắn lại, nhích cả hình lên cho chỗ rẽ nằm giữa phần còn thấy
        val row = g.thenManeuver != null && !g.thenStreet.isNullOrBlank()
        // Mũi tên ra bên phải ở vòng xoay hoặc ngã 5 trở lên sẽ chạm biển báo ở góc phải: đưa biển sang trái, dời hình sang phải
        val out = shape?.turnDeg ?: if (g.maneuver == Maneuver.ROUNDABOUT) ringExit(NavFace.exitNo(g), exitDeg) else null
        val ringSigns = signs != null && out != null && out > 20 && out < 125
        // Rẽ phải mà hình đã nhích lên thì mũi tên ngang tầm biển báo: cũng đưa biển sang trái
        val flipSigns = ringSigns || (signs != null && (row || signs.camM != null) && shape == null && g.maneuver in setOf(Maneuver.RIGHT, Maneuver.SLIGHT_RIGHT, Maneuver.SHARP_RIGHT))
        val up = if (!row) 0f else if (shape != null) lift(if (signs != null) 300f else 286f, shape.turnDeg) else when (g.maneuver) {
            Maneuver.LEFT, Maneuver.RIGHT -> 42f
            Maneuver.SLIGHT_LEFT, Maneuver.SLIGHT_RIGHT -> 36f
            Maneuver.ROUNDABOUT -> lift(308f, out ?: 0.0)
            Maneuver.ARRIVE -> 8f
            Maneuver.SHARP_LEFT, Maneuver.SHARP_RIGHT, Maneuver.UTURN -> 14f
            else -> 8f // Mũi tên dài gần hết khung, nhích nhiều sẽ chạm phần số mét
        }
        c.save(); c.translate(if (ringSigns && shape == null) 40f else 0f, -up)
        if (shape != null) realJunction(c, shape, NavFace.exitNo(g), if (signs == null) 0 else if (flipSigns) 1 else -1, col.big, road)
        else junction(c, g, exitDeg, col.big, road, bg)
        c.restore()
        c.drawRect(0f, 0f, W.toFloat(), 138f, Paint().apply { color = TEAL })
        distance(c, g, WHITE, 70f, 76f)
        line(c, street(g, shape?.takeIf { it.ring }?.turnDeg ?: exitDeg), W / 2f, 121f, text(27f, WHITE), 20f, W - 44f)
        signs?.limit?.let { SignArt.speed(c, if (flipSigns) 50f else 286f, 184f, 32f, it) }
        if (signs?.cam == true) SignArt.camera(c, if (flipSigns) 20f else 256f, if (signs.limit != null) 222f else 154f, 60f, signs.camM)
        val then2 = g.thenStreet?.takeIf { it.isNotBlank() }
        if (g.thenManeuver != null && then2 != null) {
            c.drawRect(0f, 374f, W.toFloat(), 434f, Paint().apply { color = TEAL_DARK })
            thenRow(c, g.thenManeuver, then2.tr(), 403f, WHITE, TEAL_DARK, WHITE, WHITE)
        } else g.thenManeuver?.let { m ->
            val t = text(20f, WHITE, align = Paint.Align.LEFT)
            val then = "Sau đó".tr()
            val adv = t.measureText(then)
            val w = 16f + adv + 8f + 32f + 8f
            c.drawPath(Path().apply {
                moveTo(0f, 372f); lineTo(w - 18f, 372f); quadTo(w, 372f, w, 390f); lineTo(w, 432f); lineTo(0f, 432f); close()
            }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TEAL_DARK })
            c.drawText(then, 16f, 408f, t)
            arrow(c, m, 16f + adv + 8f + 16f, 401f, 32f, WHITE, TEAL_DARK, null, null)
        }
        NavFace.drawBottomBar(c, g.eta, clock, col)
        return bmp
    }

    /** Nhích tâm ngã rẽ đang ở [cy] lên gần giữa vùng còn thấy, miễn là mũi tên ra hướng [deg] không chạm phần số mét ở trên. */
    private fun lift(cy: Float, deg: Double): Float =
        minOf(cy - 268f, cy - cos(Math.toRadians(deg)).toFloat() * 141f - 144f).coerceAtLeast(0f)

    /** Ngã 5 trở lên: vẽ đủ các nhánh theo góc thật, tô sáng nhánh cần đi. */
    private fun realJunction(c: Canvas, s: JunctionShape, exit: Int?, side: Int, main: Int, road: Int) {
        // Có biển báo thì dời tâm sang phía kia và xuống một chút ([side]: -1 biển bên phải, 1 bên trái, 0 không có)
        val cx = if (side == 0) 168f else if (side > 0) 186f else 140f
        val cy = if (side != 0) 300f else 286f
        val wide = if (s.ways >= 7) 32f else if (s.ways == 6) 36f else 40f
        val r = if (s.ring) 58f else 0f
        fun dir(d: Float, deg: Double): Pair<Float, Float> { val a = Math.toRadians(deg); return cx + sin(a).toFloat() * d to cy - cos(a).toFloat() * d }
        fun pen(color: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = w; strokeJoin = Paint.Join.ROUND; this.color = color
        }
        val gray = pen(road, wide).apply { strokeCap = Paint.Cap.ROUND }
        c.drawLine(cx, 460f, cx, cy + r, gray)
        for (b in s.branches + s.turnDeg) { val (ax, ay) = dir(r, b); val (bx, by) = dir(340f, b); c.drawLine(ax, ay, bx, by, gray) }
        if (s.ring) c.drawCircle(cx, cy, r, gray)

        val (ex, ey) = dir(112f, s.turnDeg)
        val p = Path().apply {
            moveTo(cx, 440f)
            if (s.ring) {
                lineTo(cx, cy + r)
                // Xe chạy ngược chiều kim đồng hồ quanh vòng
                arcTo(RectF(cx - r, cy - r, cx + r, cy + r), 90f, (s.turnDeg - 180.0).toFloat())
            } else {
                val (qx, qy) = dir(20f, s.turnDeg)
                lineTo(cx, cy + 20f); quadTo(cx, cy, qx, qy)
            }
            lineTo(ex, ey)
        }
        c.drawPath(p, pen(main, maxOf(14f, wide * 0.43f)).apply { strokeCap = Paint.Cap.BUTT })
        val (hx, hy) = dir(116f, s.turnDeg)
        fun tip(d: Float, off: Double): Pair<Float, Float> { val a = Math.toRadians(s.turnDeg + off); return hx + sin(a).toFloat() * d to hy - cos(a).toFloat() * d }
        val (ax, ay) = tip(26f, 0.0); val (bx, by) = tip(23f, 125.0); val (dx, dy) = tip(23f, -125.0)
        c.drawPath(Path().apply { moveTo(ax, ay); lineTo(bx, by); lineTo(dx, dy); close() }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = main })
        if (s.ring && exit != null) c.drawText(exit.toString(), cx, cy + 14f, text(38f, main, bold = true))
    }

    /** Hình ngã rẽ mẫu: đường xám, lộ trình tô sáng. Kiểu rẽ trái là hình lật của rẽ phải. */
    private fun junction(c: Canvas, g: Guidance, exitDeg: Double?, main: Int, road: Int, bg: Int) {
        var flip = false
        fun x(v: Float) = if (flip) W - v else v
        fun pen(color: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = w; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND; this.color = color
        }
        fun path(vararg v: Float) = Path().apply { moveTo(x(v[0]), v[1]); for (i in 2 until v.size step 2) lineTo(x(v[i]), v[i + 1]) }
        fun road(w: Float, vararg v: Float) = c.drawPath(path(*v), pen(road, w))
        fun route(p: Path) = c.drawPath(p, pen(main, 19f).apply { strokeCap = Paint.Cap.BUTT })
        fun head(hx: Float, hy: Float, deg: Double) {
            fun pt(r: Float, d: Double): Pair<Float, Float> { val a = Math.toRadians(deg + d); return hx + sin(a).toFloat() * r to hy - cos(a).toFloat() * r }
            val (ax, ay) = pt(29f, 0.0); val (bx, by) = pt(26f, 125.0); val (dx, dy) = pt(26f, -125.0)
            c.drawPath(Path().apply { moveTo(x(ax), ay); lineTo(x(bx), by); lineTo(x(dx), dy); close() }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = main })
        }
        fun dashes(cx: Float, w: Float) {
            road(w, cx, 450f, cx, 120f)
            val p = pen(bg, 3f).apply { strokeCap = Paint.Cap.BUTT }
            var y = 146f
            while (y < 430f) { c.drawLine(cx, y, cx, y + 14f, p); y += 28f }
        }
        when (val m = g.maneuver) {
            Maneuver.LEFT, Maneuver.RIGHT -> {
                flip = m == Maneuver.LEFT
                road(46f, 140f, 450f, 140f, 120f); road(46f, -20f, 310f, 356f, 310f)
                route(Path().apply { moveTo(x(140f), 440f); lineTo(x(140f), 332f); quadTo(x(140f), 310f, x(162f), 310f); lineTo(x(236f), 310f) }); head(244f, 310f, 90.0)
            }
            Maneuver.SLIGHT_LEFT, Maneuver.SLIGHT_RIGHT -> {
                flip = m == Maneuver.SLIGHT_LEFT
                road(46f, 148f, 450f, 148f, 120f); road(46f, 148f, 336f, 364f, 120f)
                route(path(148f, 440f, 148f, 336f, 208f, 276f)); head(210f, 274f, 45.0)
            }
            Maneuver.SHARP_LEFT, Maneuver.SHARP_RIGHT -> {
                flip = m == Maneuver.SHARP_LEFT
                road(46f, 146f, 450f, 146f, 120f); road(46f, 146f, 214f, 382f, 450f)
                route(path(146f, 440f, 146f, 214f, 226f, 294f)); head(230f, 298f, 135.0)
            }
            Maneuver.UTURN -> {
                dashes(168f, 124f)
                route(Path().apply { moveTo(200f, 440f); lineTo(200f, 236f); arcTo(RectF(136f, 204f, 200f, 268f), 0f, -180f); lineTo(136f, 322f) }); head(136f, 326f, 180.0)
            }
            Maneuver.KEEP_LEFT, Maneuver.KEEP_RIGHT -> {
                fun arm(to: Float, top: Float) = Path().apply { moveTo(150f, 450f); lineTo(150f, 350f); cubicTo(150f, 295f, to, 285f, to, top) }
                c.drawPath(arm(92f, 120f), pen(road, 44f)); c.drawPath(arm(208f, 120f), pen(road, 44f))
                val to = if (m == Maneuver.KEEP_LEFT) 92f else 208f
                route(arm(to, 212f)); head(to, 206f, 0.0)
            }
            Maneuver.RAMP_LEFT, Maneuver.RAMP_RIGHT -> {
                flip = m == Maneuver.RAMP_LEFT
                fun ramp(top: Float) = Path().apply { moveTo(x(146f), 450f); lineTo(x(146f), 380f); cubicTo(x(146f), 310f, x(216f), 310f, x(216f), top) }
                road(60f, 146f, 450f, 146f, 120f); c.drawPath(ramp(120f), pen(road, 38f))
                route(ramp(222f)); head(216f, 216f, 0.0)
            }
            Maneuver.MERGE -> {
                road(54f, 160f, 450f, 160f, 120f)
                c.drawPath(Path().apply { moveTo(300f, 450f); cubicTo(290f, 370f, 165f, 380f, 160f, 280f) }, pen(road, 38f))
                route(path(160f, 440f, 160f, 214f)); head(160f, 206f, 0.0)
            }
            Maneuver.ROUNDABOUT -> {
                val cx = 150f; val cy = 308f; val rr = 60f
                val deg = ringExit(NavFace.exitNo(g), exitDeg)
                road(42f, cx, 450f, cx, cy + rr); road(42f, cx, cy - rr, cx, 120f); road(42f, -90f, cy, cx - rr, cy); road(42f, cx + rr, cy, 356f, cy)
                fun dir(r: Float, d: Double): Pair<Float, Float> { val a = Math.toRadians(d); return cx + sin(a).toFloat() * r to cy - cos(a).toFloat() * r }
                if (deg != null) { val (ax, ay) = dir(rr, deg); val (bx, by) = dir(260f, deg); road(42f, ax, ay, bx, by) }
                c.drawCircle(cx, cy, rr, pen(road, 42f))
                val box = RectF(cx - rr, cy - rr, cx + rr, cy + rr)
                if (deg != null) {
                    val (ax, ay) = dir(108f, deg); val (hx, hy) = dir(112f, deg)
                    route(Path().apply { moveTo(cx, 440f); lineTo(cx, cy + rr); arcTo(box, 90f, (deg - 180.0).toFloat()); lineTo(ax, ay) }); head(hx, hy, deg)
                    NavFace.exitNo(g)?.let { c.drawText(it.toString(), cx, cy + 14f, text(40f, main, bold = true)) }
                } else {
                    route(Path().apply { moveTo(cx, 440f); lineTo(cx, cy + rr); arcTo(box, 90f, -250f) }); val (hx, hy) = dir(rr, -76.0); head(hx, hy + 4f, 190.0)
                }
            }
            Maneuver.ARRIVE -> {
                dashes(168f, 64f)
                route(path(168f, 440f, 168f, 268f)); arrow(c, m, 168f, 210f, 104f, main, bg, null, null)
            }
            Maneuver.FERRY -> ManeuverIcon.draw(c, m, 160f, 286f, 210f, main, bg = bg)
            else -> { dashes(168f, 64f); route(path(168f, 440f, 168f, 214f)); head(168f, 206f, 0.0) }
        }
    }

    // ---------------------------------------------------------------- Mũi tên nét tròn, vẽ trong khung 24×24

    private fun arrow(c: Canvas, m: String, cx: Float, cy: Float, size: Float, color: Int, bg: Int, exit: Int?, exitDeg: Double?) {
        val z = size / 24f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 3.2f * z; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; this.color = color
        }
        var flip = false
        fun x(v: Float) = cx + (if (flip) 12f - v else v - 12f) * z
        fun y(v: Float) = cy + (v - 12f) * z
        fun poly(vararg v: Float, paint: Paint = p) {
            c.drawPath(Path().apply { moveTo(x(v[0]), y(v[1])); for (i in 2 until v.size step 2) lineTo(x(v[i]), y(v[i + 1])) }, paint)
        }
        /** Đầu mũi tên tại (tx, ty), hướng [deg] (0 = lên, dương = phải). */
        fun head(tx: Float, ty: Float, deg: Double, len: Float = 6.4f) {
            fun leg(d: Double): Pair<Float, Float> { val a = Math.toRadians(deg + d); return tx + sin(a).toFloat() * len to ty - cos(a).toFloat() * len }
            val (ax, ay) = leg(135.0); val (bx, by) = leg(-135.0)
            poly(ax, ay, tx, ty, bx, by)
        }
        val faint = Paint(p).apply { alpha = 90 }
        if (exitDeg != null && m != Maneuver.ROUNDABOUT) {
            // Góc rẽ thật: thân đứng rồi bẻ đúng góc, canh cả hình vào giữa khung
            val a = Math.toRadians(exitDeg)
            val sx = sin(a).toFloat(); val sy = -cos(a).toFloat()
            fun leg(d: Double): Pair<Float, Float> { val k = a + Math.toRadians(d); return sx * 12.5f + sin(k).toFloat() * 6.4f to sy * 12.5f - cos(k).toFloat() * 6.4f }
            val (lx, ly) = leg(135.0); val (rx, ry) = leg(-135.0)
            val xs = floatArrayOf(0f, sx * 12.5f, lx, rx); val ys = floatArrayOf(0f, 10f, sy * 12.5f, ly, ry)
            val w = xs.max() - xs.min(); val h = ys.max() - ys.min()
            val k = minOf(1.25f, 18.5f / maxOf(w, h))
            val ox = 12f - (xs.max() + xs.min()) / 2 * k; val oy = 12.5f - (ys.max() + ys.min()) / 2 * k
            fun px(v: Float) = x(ox + v * k)
            fun py(v: Float) = y(oy + v * k)
            c.drawPath(Path().apply {
                moveTo(px(0f), py(10f)); lineTo(px(0f), py(3.4f)); quadTo(px(0f), py(0f), px(sx * 3.4f), py(sy * 3.4f))
                lineTo(px(sx * 12.5f), py(sy * 12.5f))
                moveTo(px(lx), py(ly)); lineTo(px(sx * 12.5f), py(sy * 12.5f)); lineTo(px(rx), py(ry))
            }, p)
            return
        }
        when (m) {
            Maneuver.LEFT, Maneuver.RIGHT -> {
                flip = m == Maneuver.LEFT
                c.drawPath(Path().apply { moveTo(x(6f), y(21f)); lineTo(x(6f), y(12f)); quadTo(x(6f), y(8f), x(10f), y(8f)); lineTo(x(19f), y(8f)) }, p)
                head(19f, 8f, 90.0)
            }
            Maneuver.SLIGHT_LEFT, Maneuver.SLIGHT_RIGHT -> {
                flip = m == Maneuver.SLIGHT_LEFT
                poly(8f, 21.5f, 8f, 14.5f, 17f, 5.5f); head(17.5f, 5f, 45.0)
            }
            Maneuver.SHARP_LEFT, Maneuver.SHARP_RIGHT -> {
                flip = m == Maneuver.SHARP_LEFT
                poly(6f, 21.5f, 6f, 4.5f, 17.5f, 16f); head(18f, 16.5f, 135.0)
            }
            Maneuver.UTURN -> {
                c.drawPath(Path().apply {
                    moveTo(x(17f), y(21f)); lineTo(x(17f), y(9f))
                    arcTo(RectF(x(7f), y(4f), x(17f), y(14f)), 0f, -180f); lineTo(x(7f), y(16.5f))
                }, p)
                head(7f, 17f, 180.0, 5.6f)
            }
            Maneuver.KEEP_LEFT, Maneuver.KEEP_RIGHT -> {
                flip = m == Maneuver.KEEP_RIGHT
                c.drawPath(Path().apply { moveTo(x(12f), y(16f)); cubicTo(x(12f), y(12f), x(18.5f), y(12f), x(18.5f), y(5f)) }, faint)
                c.drawPath(Path().apply { moveTo(x(12f), y(21.5f)); lineTo(x(12f), y(16.5f)); cubicTo(x(12f), y(12f), x(6f), y(12f), x(6f), y(4f)) }, p)
                head(6f, 3.6f, 0.0, 5.4f)
            }
            Maneuver.RAMP_LEFT, Maneuver.RAMP_RIGHT -> {
                flip = m == Maneuver.RAMP_LEFT
                poly(7f, 13f, 7f, 3f, paint = faint)
                poly(7f, 21.5f, 7f, 16.5f, 17f, 6.5f); head(17.5f, 6f, 45.0)
            }
            Maneuver.MERGE -> {
                c.drawPath(Path().apply { moveTo(x(6f), y(21.5f)); quadTo(x(6.5f), y(14f), x(13f), y(11.5f)) }, faint)
                poly(14f, 21.5f, 14f, 4f); head(14f, 3.5f, 0.0)
            }
            Maneuver.ROUNDABOUT -> if (ringExit(exit, exitDeg) == null) {
                // Không biết ra hướng nào: mũi tên chạy quanh vòng
                val r = 6.6f
                val b = RectF(x(12f - r), y(9.6f - r), x(12f + r), y(9.6f + r))
                c.drawPath(Path().apply { moveTo(x(12f), y(22.4f)); lineTo(x(12f), y(9.6f + r)); arcTo(b, 90f, -255f) }, p)
                head(12f - r + 0.1f, 11.6f, 188.0, 4.8f)
            } else {
                val deg = ringExit(exit, exitDeg)!!
                val a = Math.toRadians(deg)
                val sx = sin(a).toFloat(); val sy = -cos(a).toFloat()
                // Dời tâm vòng ngược phía lối ra cho cả hình nằm giữa
                val ox = 12f - sx * 2.6f; val oy = 11f - sy * 2f
                val r = 5.4f
                c.drawCircle(x(ox), y(oy), r * z, Paint(p).apply { strokeWidth = 2.8f * z })
                poly(ox, oy + r, ox, 22.4f)
                val tx = ox + sx * 14f; val ty = oy + sy * (if (abs(deg) < 60) 11f else 14f)
                poly(ox + sx * r, oy + sy * r, tx, ty); head(tx, ty, deg, 4.8f)
                if (exit != null) {
                    val t = text(6.4f * z, color, bold = true)
                    c.drawText(exit.toString(), x(ox), y(oy) + t.textSize * 0.36f, t)
                }
            }
            Maneuver.ARRIVE -> {
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
                c.drawPath(Path().apply {
                    moveTo(x(12f), y(22f)); cubicTo(x(12f), y(22f), x(19f), y(14.6f), x(19f), y(9.5f))
                    cubicTo(x(19f), y(5.63f), x(15.87f), y(2.5f), x(12f), y(2.5f))
                    cubicTo(x(8.13f), y(2.5f), x(5f), y(5.63f), x(5f), y(9.5f))
                    cubicTo(x(5f), y(14.6f), x(12f), y(22f), x(12f), y(22f)); close()
                }, fill)
                c.drawCircle(x(12f), y(9.5f), 2.6f * z, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = bg })
            }
            Maneuver.STRAIGHT -> { poly(12f, 21.5f, 12f, 3.5f); head(12f, 3f, 0.0, 8f) }
            else -> ManeuverIcon.draw(c, m, cx, cy, size, color, exit, bg = bg)
        }
    }
}
