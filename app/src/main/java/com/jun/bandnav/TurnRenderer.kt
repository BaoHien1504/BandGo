package com.jun.bandnav

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Vẽ bản đồ kiểu Google Maps cho cả màn hình band (336 × 480).
 * NavFace vẽ banner, ô "Sau đó" và thanh thời gian đè lên trên; [blocked] là các vùng đó,
 * để tên đường không đặt vào chỗ bị che.
 */
object TurnRenderer {
    const val W = 336
    const val H = 480
    private const val CX = W / 2f
    /** Vị trí ngã rẽ trên màn hình (chế độ gần). */
    private const val TURN_Y = 255f
    /** Vị trí của mình trên màn hình (chế độ còn xa). */
    private const val AHEAD_Y = 320f
    private const val PX_PER_M = 0.85f
    /** Có vị trí thật: ngã rẽ ở y này, mình cách tối đa REAL_SPAN_PX phía dưới. */
    private const val REAL_TURN_Y = 235f
    private const val REAL_SPAN_PX = 170f
    /** Thu nhỏ tối đa: còn thấy được cả mình lẫn ngã rẽ cách khoảng 950 m. */
    private const val MIN_PX_PER_M = 0.18f
    /** Mũi tên vị trí cách ngã rẽ tối đa ngần này (px) để luôn nằm trên thanh thời gian. */
    private const val ME_MAX_PX = 140f

    private const val WHITE = 0xFFFFFFFF.toInt()
    private val ROAD_WIDTH = floatArrayOf(15f, 12f, 8f, 5f)

    /** Vùng còn thấy được bản đồ (dưới banner, trên thanh thời gian). */
    private val VISIBLE = RectF(4f, 132f, W - 4f, 426f)

    /**
     * @param meDistM khoảng cách từ mình tới ngã rẽ (m), để đặt mũi tên vị trí; null = mặc định
     * @param blocked các vùng bị banner / ô "Sau đó" / thanh thời gian che
     */
    fun draw(scene: TurnScene, meDistM: Double?, blocked: List<RectF>, col: BandColors): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(col.mapBg)

        // Có vị trí thật + đường đi thật: xoay để mình ở dưới, ngã rẽ ở trên, thu nhỏ cho vừa cả hai
        val meReal = scene.me?.takeIf { !scene.ahead }
        val crow = meReal?.let { Geo.distance(it, scene.junction) } ?: 0.0
        val pxPerM = if (meReal != null && crow > 1) (REAL_SPAN_PX / crow.toFloat()).coerceIn(MIN_PX_PER_M, PX_PER_M) else PX_PER_M
        val viewBearing = if (meReal != null && crow > 20) Geo.bearing(meReal, scene.junction) else scene.viewBearing
        val originY = if (scene.ahead) AHEAD_Y else if (meReal != null) REAL_TURN_Y else TURN_Y
        val b = Geo.toRad(viewBearing)
        val cosB = cos(b).toFloat()
        val sinB = sin(b).toFloat()
        fun project(p: LatLon): Pair<Float, Float> {
            val (e, n) = Geo.toLocal(scene.junction, p)
            val ef = e.toFloat()
            val nf = n.toFloat()
            val x = ef * cosB - nf * sinB
            val fwd = ef * sinB + nf * cosB
            return (CX + x * pxPerM) to (originY - fwd * pxPerM)
        }
        fun pathOf(pts: List<LatLon>): Path {
            val path = Path()
            pts.forEachIndexed { i, p ->
                val (x, y) = project(p)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            return path
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        // Đường xung quanh: nhỏ trước, lớn sau.
        for (rank in 3 downTo 0) {
            stroke.color = if (rank <= 1) col.roadMajor else col.road
            stroke.strokeWidth = ROAD_WIDTH[rank]
            for (road in scene.roads) if (road.rank == rank) c.drawPath(pathOf(road.points), stroke)
        }

        // Lộ trình: chỉ phần phía trước mình.
        val meDist = (meDistM ?: (ME_MAX_PX / PX_PER_M).toDouble()).coerceAtLeast(0.0)
        val route: List<LatLon> = if (scene.ahead) {
            scene.outgoing.orEmpty()
        } else if (meReal != null) {
            scene.incoming + scene.outgoing.orEmpty().drop(1)
        } else {
            val inc = if (scene.incoming.size >= 2) TurnPlanner.walk(scene.incoming.reversed(), meDist).reversed() else scene.incoming
            inc + scene.ring.orEmpty() + scene.outgoing.orEmpty()
        }
        if (route.size >= 2) {
            stroke.color = col.routeEdge; stroke.strokeWidth = 19f
            c.drawPath(pathOf(route), stroke)
            stroke.color = col.route; stroke.strokeWidth = 13f
            c.drawPath(pathOf(route), stroke)
        }

        // Mũi tên rẽ trắng viền tối ngay chỗ rẽ.
        if (!scene.ahead) {
            val arrow: List<LatLon>? = when {
                scene.ring != null && scene.outgoing != null -> TurnPlanner.walk(scene.outgoing, 50.0)
                scene.outgoing != null && scene.incoming.isNotEmpty() ->
                    TurnPlanner.walk(scene.incoming.reversed(), 40.0).reversed() + TurnPlanner.walk(scene.outgoing, 55.0).drop(1)
                else -> null
            }
            if (arrow != null && arrow.size >= 2) drawTurnArrow(c, arrow.map { project(it) }, col)
        }

        // Tên đường
        val routeScreen = route.map { project(it) }
        val routeSet = route.toSet()
        drawLabels(c, scene.roads, ::project, routeScreen, { r -> r.points.count { it in routeSet } >= 2 }, blocked, col.label, col.halo)

        // Cờ điểm đến (kiểu ghim đỏ của Google Maps) nếu nằm trong khung hình
        scene.dest?.let { d ->
            val (px, py) = project(d)
            if (px in 16f..(W - 16f) && py in 150f..(H - 50f)) drawPin(c, px, py)
        }

        // Mũi tên vị trí của mình
        val meX: Float
        val meY: Float
        if (meReal != null) {
            val (x, y) = project(meReal)
            meX = x.coerceIn(24f, W - 24f); meY = y.coerceIn(150f, 410f)
        } else {
            meX = CX
            meY = if (scene.ahead) AHEAD_Y else (TURN_Y + (meDist * PX_PER_M).toFloat().coerceAtMost(ME_MAX_PX))
        }
        val me = Path().apply {
            moveTo(meX, meY - 26f)
            lineTo(meX - 18f, meY + 14f)
            lineTo(meX, meY + 4f)
            lineTo(meX + 18f, meY + 14f)
            close()
        }
        val meStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 6f; color = WHITE; strokeJoin = Paint.Join.ROUND
        }
        c.drawPath(me, meStroke)
        c.drawPath(me, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col.me })

        return bmp
    }

    /** Ghim đỏ: mũi ghim chạm đúng điểm (x, y). */
    private fun drawPin(c: Canvas, x: Float, y: Float) {
        val r = 15f
        val cy = y - 30f
        val pin = Path().apply {
            moveTo(x, y)
            cubicTo(x - 6f, y - 10f, x - r, cy + 8f, x - r, cy)
            arcTo(android.graphics.RectF(x - r, cy - r, x + r, cy + r), 180f, 180f, false)
            cubicTo(x + r, cy + 8f, x + 6f, y - 10f, x, y)
            close()
        }
        c.drawPath(pin, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5f; color = WHITE })
        c.drawPath(pin, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEA4335.toInt() })
        c.drawCircle(x, cy, 5.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB31412.toInt() })
    }

    private fun drawTurnArrow(c: Canvas, pts: List<Pair<Float, Float>>, col: BandColors) {
        val (x2, y2) = pts.last()
        var k = pts.size - 2
        while (k > 0 && hypot(x2 - pts[k].first, y2 - pts[k].second) < 4f) k--
        val (x1, y1) = pts[k]
        val ang = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
        val hl = 20f
        val sx = x2 - (cos(ang) * hl * 0.6).toFloat()
        val sy = y2 - (sin(ang) * hl * 0.6).toFloat()
        val shaft = Path()
        pts.forEachIndexed { i, (x, y) ->
            when {
                i == 0 -> shaft.moveTo(x, y)
                i == pts.size - 1 -> shaft.lineTo(sx, sy)
                else -> shaft.lineTo(x, y)
            }
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        p.color = col.routeEdge; p.strokeWidth = 10f; c.drawPath(shaft, p)
        p.color = WHITE; p.strokeWidth = 5f; c.drawPath(shaft, p)
        fun tri(s: Float) = Path().apply {
            moveTo(x2 + (cos(ang) * s * 6).toFloat(), y2 + (sin(ang) * s * 6).toFloat())
            lineTo(x2 - (cos(ang - 0.62) * hl * s).toFloat(), y2 - (sin(ang - 0.62) * hl * s).toFloat())
            lineTo(x2 - (cos(ang + 0.62) * hl * s).toFloat(), y2 - (sin(ang + 0.62) * hl * s).toFloat())
            close()
        }
        val f = Paint(Paint.ANTI_ALIAS_FLAG)
        f.color = col.routeEdge; c.drawPath(tri(1.3f), f)
        f.color = WHITE; c.drawPath(tri(1f), f)
    }

    // ---------------------------------------------------------------- Tên đường

    private class Run(val pts: List<Pair<Float, Float>>, val length: Float)

    /**
     * Ghi tên đường, không đè lên lộ trình, các vùng [blocked] và tên khác.
     * @param size cỡ chữ (đường trên lộ trình to hơn một chút)
     * @param search false: chỉ thử giữa đoạn đường (bản đồ band); true: tìm chỗ trống trong phần nhìn thấy,
     *   tên đường nằm trên lộ trình thì đặt cạnh lộ trình
     * @param avoid các nét khác cũng không được đè lên (tuyến phụ)
     */
    internal fun drawLabels(
        c: Canvas,
        roads: List<Road>,
        project: (LatLon) -> Pair<Float, Float>,
        route: List<Pair<Float, Float>>,
        isOnRoute: (Road) -> Boolean,
        blocked: List<RectF>,
        labelColor: Int,
        haloColor: Int,
        visible: RectF = VISIBLE,
        size: Float = 15f,
        max: Int = 6,
        search: Boolean = false,
        avoid: List<List<Pair<Float, Float>>> = emptyList(),
    ) {
        val k = size / 15f
        // Đường có tên, ưu tiên đường nằm trên lộ trình rồi đường lớn
        val named = roads.filter { !it.name.isNullOrBlank() && !it.roundabout }
        val onRoute = named.filter(isOnRoute).toSet()
        val order = named.sortedWith(compareBy<Road>({ if (it in onRoute) 0 else 1 }, { it.rank }, { -pathLen(it.points) }))

        val routeSamples = sample(route, 6f) + avoid.flatMap { sample(it, 6f) }
        val placed = ArrayList<RectF>()
        val seen = HashSet<String>()
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = labelColor; textAlign = Paint.Align.CENTER }
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = haloColor; textAlign = Paint.Align.CENTER; style = Paint.Style.STROKE
            strokeWidth = 5f * k; strokeJoin = Paint.Join.ROUND
        }
        var count = 0
        next@ for (road in order) {
            if (count >= max) break
            val name = road.name!!.let { if (it.length > 26) it.take(25) + "…" else it }
            if (fold(name) in seen) continue
            val ts = if (road in onRoute) size * 17f / 15f else size
            fill.textSize = ts; halo.textSize = ts
            fill.typeface = if (road in onRoute) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            halo.typeface = fill.typeface
            val tw = fill.measureText(name)
            val need = tw + 14f
            val runs = runsOf(road.points.map(project)).filter { it.length >= need }.sortedByDescending { it.length }
            // Bản đồ band: mỗi tên chỉ xét một đoạn đường (như trước nay)
            if (!search) seen.add(fold(name))
            val spots = runs.asSequence().flatMap { run ->
                if (!search) sequenceOf(run to run.length / 2f)
                else {
                    // Các điểm còn thấy được dọc đoạn đường, gần giữa phần nhìn thấy thử trước
                    val ds = generateSequence(tw / 2f) { it + size }.takeWhile { it <= run.length - tw / 2f }.take(400)
                        .filter { d -> pointAt(run.pts, d).let { (x, y) -> visible.contains(x, y) } }.toList()
                    val mid = if (ds.isEmpty()) 0f else (ds.first() + ds.last()) / 2f
                    ds.sortedBy { abs(it - mid) }.asSequence().map { run to it }
                }
            }
            for ((run, along) in spots) {
                val (px, py) = pointAt(run.pts, along)
                val (ax, ay) = run.pts.first()
                val (bx, by) = run.pts.last()
                var ang = Math.toDegrees(atan2((by - ay).toDouble(), (bx - ax).toDouble()))
                if (ang > 90) ang -= 180
                if (ang < -90) ang += 180
                val hw = tw / 2f + 3f
                val hh = ts / 2f + 3f
                val out = if (search && road in onRoute) hh + 8f + 7f * k else 0f
                val nx = (-sin(Math.toRadians(ang)) * out).toFloat(); val ny = (cos(Math.toRadians(ang)) * out).toFloat()
                for (side in if (out > 0f) listOf(1f, -1f) else listOf(0f)) {
                val mx = px + nx * side; val my = py + ny * side
                val box = rotatedBounds(mx, my, hw, hh, ang)
                if (!visible.contains(box)) continue
                if (blocked.any { RectF.intersects(it, box) }) continue
                if (placed.any { RectF.intersects(it, box) }) continue
                if (routeSamples.any { (x, y) -> insideRotated(x, y, mx, my, hw + 7f, hh + 7f, ang) }) continue
                c.save()
                c.rotate(ang.toFloat(), mx, my)
                val base = my + ts * 0.35f
                c.drawText(name, mx, base, halo)
                c.drawText(name, mx, base, fill)
                c.restore()
                placed.add(box)
                seen.add(fold(name))
                count++
                continue@next
                }
            }
        }
    }

    /** Chia đường thành các đoạn gần thẳng (đổi hướng không quá 20°). */
    private fun runsOf(pts: List<Pair<Float, Float>>): List<Run> {
        val out = ArrayList<Run>()
        var i = 0
        while (i < pts.size - 1) {
            val dir0 = atan2((pts[i + 1].second - pts[i].second).toDouble(), (pts[i + 1].first - pts[i].first).toDouble())
            var j = i + 1
            var len = segLen(pts[i], pts[i + 1])
            while (j + 1 < pts.size) {
                val d = atan2((pts[j + 1].second - pts[j].second).toDouble(), (pts[j + 1].first - pts[j].first).toDouble())
                var diff = abs(Math.toDegrees(d - dir0)) % 360
                if (diff > 180) diff = 360 - diff
                if (diff > 20) break
                len += segLen(pts[j], pts[j + 1])
                j++
            }
            out.add(Run(pts.subList(i, j + 1), len))
            i = j
        }
        return out
    }

    private fun segLen(a: Pair<Float, Float>, b: Pair<Float, Float>) = hypot(b.first - a.first, b.second - a.second)

    private fun pathLen(p: List<LatLon>): Double {
        var s = 0.0
        for (k in 1 until p.size) s += Geo.distance(p[k - 1], p[k])
        return s
    }

    private fun pointAt(pts: List<Pair<Float, Float>>, at: Float): Pair<Float, Float> {
        var left = at
        for (k in 1 until pts.size) {
            val l = segLen(pts[k - 1], pts[k])
            if (l >= left && l > 0f) {
                val t = left / l
                return (pts[k - 1].first + (pts[k].first - pts[k - 1].first) * t) to
                    (pts[k - 1].second + (pts[k].second - pts[k - 1].second) * t)
            }
            left -= l
        }
        return pts.last()
    }

    private fun sample(pts: List<Pair<Float, Float>>, step: Float): List<Pair<Float, Float>> {
        if (pts.size < 2) return pts
        val out = ArrayList<Pair<Float, Float>>()
        for (k in 1 until pts.size) {
            val (x0, y0) = pts[k - 1]
            val (x1, y1) = pts[k]
            val n = (hypot(x1 - x0, y1 - y0) / step).toInt().coerceAtLeast(1)
            for (s in 0 until n) out.add((x0 + (x1 - x0) * s / n) to (y0 + (y1 - y0) * s / n))
        }
        out.add(pts.last())
        return out
    }

    private fun rotatedBounds(cx: Float, cy: Float, hw: Float, hh: Float, deg: Double): RectF {
        val a = Math.toRadians(deg)
        val ca = abs(cos(a)).toFloat()
        val sa = abs(sin(a)).toFloat()
        val ex = hw * ca + hh * sa
        val ey = hw * sa + hh * ca
        return RectF(cx - ex, cy - ey, cx + ex, cy + ey)
    }

    private fun insideRotated(px: Float, py: Float, cx: Float, cy: Float, hw: Float, hh: Float, deg: Double): Boolean {
        val a = Math.toRadians(-deg)
        val dx = px - cx
        val dy = py - cy
        val x = dx * cos(a) - dy * sin(a)
        val y = dx * sin(a) + dy * cos(a)
        return abs(x) <= hw && abs(y) <= hh
    }
}
