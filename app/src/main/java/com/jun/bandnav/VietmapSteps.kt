package com.jun.bandnav

import kotlin.math.abs

/**
 * Một chỉ dẫn thô của Vietmap Route v4.
 * @param start interval[0]. Thực tế KHÔNG khớp với nét đường trả về (chuyến thử 22/12/2026: càng về cuối càng lệch, tới hơn 1 km)
 * @param dist quãng đường từ chỉ dẫn này tới chỉ dẫn kế tiếp (m)
 */
class VietmapIns(val sign: Int, val start: Int, val dist: Double, val text: String, val street: String?, val exitNo: Int? = null)

/**
 * Đổi chỉ dẫn của Vietmap sang bước rẽ của app.
 * Vietmap không công bố bảng mã "sign" dạng chữ nên hiểu theo GraphHopper, và đối chiếu với góc rẽ thật của nét đường.
 */
object VietmapSteps {
    class Out(val steps: List<NavStep>, val note: String)

    fun maneuver(sign: Int): String? = when (sign) {
        -98, -8, 8 -> Maneuver.UTURN
        -7 -> Maneuver.KEEP_LEFT
        -3 -> Maneuver.SHARP_LEFT
        -2 -> Maneuver.LEFT
        -1 -> Maneuver.SLIGHT_LEFT
        0 -> Maneuver.STRAIGHT
        1 -> Maneuver.SLIGHT_RIGHT
        2 -> Maneuver.RIGHT
        3 -> Maneuver.SHARP_RIGHT
        4 -> Maneuver.ARRIVE
        6 -> Maneuver.ROUNDABOUT
        7 -> Maneuver.KEEP_RIGHT
        else -> null
    }

    /** Hướng rẽ theo góc (độ, dương = phải). */
    fun byAngle(a: Double): String = when {
        abs(a) < 20 -> Maneuver.STRAIGHT
        abs(a) > 160 -> Maneuver.UTURN
        a > 120 -> Maneuver.SHARP_RIGHT
        a > 45 -> Maneuver.RIGHT
        a > 0 -> Maneuver.SLIGHT_RIGHT
        a < -120 -> Maneuver.SHARP_LEFT
        a < -45 -> Maneuver.LEFT
        else -> Maneuver.SLIGHT_LEFT
    }

    /** Các cách tính vị trí chỗ rẽ (m từ đầu tuyến), cách nào khớp khúc cua của nét đường nhất thì dùng. */
    private fun candidates(line: Line, ins: List<VietmapIns>): List<Pair<String, DoubleArray>> {
        val out = ArrayList<Pair<String, DoubleArray>>()
        val total = ins.sumOf { it.dist }
        if (total > 0) {
            val k = line.length / total
            var sum = 0.0
            out += "quãng đường" to DoubleArray(ins.size) { i -> (sum * k).also { sum += ins[i].dist } }
        }
        val n = line.p.size - 1
        out += "chỉ số" to DoubleArray(ins.size) { line.cum[ins[it].start.coerceIn(0, n)] }
        val last = ins.maxOf { it.start }
        if (last > 0 && last != n) out += "chỉ số co giãn" to DoubleArray(ins.size) { line.cum[(ins[it].start.toLong() * n / last).toInt().coerceIn(0, n)] }
        return out
    }

    fun convert(pts: List<LatLon>, ins: List<VietmapIns>): Out {
        val line = Line(pts)
        val turns = ins.indices.filter { it > 0 && ins[it].sign in CHECK }
        val cand = candidates(line, ins)
        val score = cand.map { (_, at) -> turns.count { line.bend(at[it], ins[it].sign, 60.0) != null } }
        val best = score.indices.maxByOrNull { score[it] }!!      // bằng điểm thì lấy cách đứng trước (quãng đường)
        val at = cand[best].second
        val fit = align(line, ins, at)

        val steps = ArrayList<NavStep>()
        val bad = ArrayList<String>()
        var last = 0.0
        ins.forEachIndexed { i, x ->
            // Điểm xuất phát, điểm dừng giữa đường, ra khỏi vòng xoay: không phải bước rẽ
            if ((i == 0 && x.sign != 4) || x.sign == 5 || x.sign == -6) return@forEachIndexed
            if (x.sign == 4) return@forEachIndexed   // đến nơi: thêm ở cuối
            val near = fit.bend[i]
            val along = fit.at[i].coerceIn(minOf(last + 1, line.length), line.length)
            val ang = line.angle(along)
            val known = maneuver(x.sign)
            val m = known ?: byAngle(ang)
            if (known == null) bad += "mã lạ ${x.sign} (góc ${ang.toInt()}°)"
            if (x.sign in CHECK && near == null) bad += "mã ${x.sign} nhưng góc ${ang.toInt()}°" + (x.street?.let { " ở $it" } ?: "")
            // Đi thẳng, chỉ đổi tên đường: không cần báo
            if (m == Maneuver.STRAIGHT) return@forEachIndexed
            last = along
            // Câu của Vietmap là bản dịch máy ("ở bên phải", "rẽ trái ngay lập tức", "Kết thúc!"): để trống cho app tự ghép
            steps += NavStep(m, x.street, "", line.at(along), along,
                exitNo = if (m == Maneuver.ROUNDABOUT) x.exitNo ?: EXIT.find(fold(x.text))?.groupValues?.get(1)?.toIntOrNull() else null)
        }
        steps += NavStep(Maneuver.ARRIVE, null, "Đến nơi", pts.last())
        val note = "Vietmap: ${ins.size} chỉ dẫn, mã rẽ ${ins.joinToString(" ") { it.sign.toString() }}; vị trí theo ${cand[best].first}, khớp khúc cua ${turns.count { fit.bend[it] != null }}/${turns.size}" +
            " (" + cand.indices.filter { it != best }.joinToString(", ") { "${cand[it].first} ${score[it]}/${turns.size}" } + ")" +
            "; ${pts.size} điểm, chỉ số cuối ${ins.maxOf { it.start }}; nét ${line.length.toInt()}m, tổng bước ${ins.sumOf { it.dist }.toInt()}m; bước ${ins.joinToString(" ") { it.dist.toInt().toString() }}" +
            (if (bad.isEmpty()) "" else "; chưa khớp: " + bad.take(8).joinToString("; "))
        return Out(steps, note)
    }

    private val CHECK = setOf(-3, -2, 2, 3)

    private class Fit(val at: DoubleArray, val bend: Array<Double?>)

    /**
     * Gắn từng chỗ rẽ vào một khúc cua riêng. Xét cả chuỗi cùng lúc: độ lệch của hai chỗ rẽ liền nhau phải gần bằng nhau,
     * nên hai lần rẽ sát nhau (nút giao, cách vài chục mét) không bị gắn chung một khúc.
     */
    private fun align(line: Line, ins: List<VietmapIns>, at: DoubleArray): Fit {
        class Node(val x: Double, val bend: Boolean, val cost: Double) { var sum = 0.0; var prev: Node? = null }
        val idx = ins.indices.filter { it > 0 && (ins[it].sign in CHECK || ins[it].sign == 1 || ins[it].sign == -1) }
        val out = Fit(at.copyOf(), arrayOfNulls(ins.size))
        if (idx.isEmpty()) return out
        var before: List<Node> = emptyList()
        val layers = ArrayList<List<Node>>()
        idx.forEachIndexed { k, i ->
            val nodes = line.bends(at[i], ins[i].sign, 80.0).map { (x, g) -> Node(x, true, (90 - minOf(g, 90.0)) * 0.15 + abs(x - at[i]) * 0.1) } +
                Node(at[i], false, 45.0)
            for (n in nodes) {
                if (k == 0) { n.sum = n.cost; continue }
                val p = idx[k - 1]
                val gap = at[i] - at[p]
                var top = Double.MAX_VALUE
                for (b in before) {
                    // Không đảo thứ tự, không dồn hai chỗ rẽ vào một điểm
                    if (n.x < b.x + maxOf(3.0, minOf(gap * 0.3, 15.0))) continue
                    val c = b.sum + minOf(abs((n.x - at[i]) - (b.x - at[p])), 60.0)
                    if (c < top) { top = c; n.prev = b }
                }
                n.sum = if (n.prev == null) Double.MAX_VALUE else top + n.cost
            }
            // Không nối được với bước trước: bắt đầu lại từ đây
            if (nodes.all { it.sum == Double.MAX_VALUE }) for (n in nodes) { n.prev = before.minByOrNull { it.sum }; n.sum = (n.prev?.sum ?: 0.0) + n.cost + 60 }
            before = nodes; layers += nodes
        }
        var n: Node? = before.minByOrNull { it.sum }
        for (k in idx.indices.reversed()) {
            val i = idx[k]; val cur = n ?: break
            out.at[i] = cur.x
            if (cur.bend) out.bend[i] = cur.x
            n = cur.prev
        }
        // Bước không có khúc cua để dò (giữ trái/phải, vòng xoay…): lệch theo các chỗ rẽ hai bên
        val known = idx.filter { out.bend[it] != null }
        for (i in ins.indices) {
            if (i == 0 || out.bend[i] != null) continue
            val a = known.lastOrNull { it < i }; val b = known.firstOrNull { it > i }
            val da = a?.let { out.at[it] - at[it] }; val db = b?.let { out.at[it] - at[it] }
            val off = if (da != null && db != null) {
                val w = if (at[b!!] > at[a!!]) (at[i] - at[a]) / (at[b] - at[a]) else 0.5
                da + (db - da) * w
            } else da ?: db ?: 0.0
            out.at[i] = (at[i] + off).coerceIn(0.0, line.length)
        }
        return out
    }

    /** Nét đường kèm quãng cộng dồn. */
    class Line(val p: List<LatLon>) {
        val cum = DoubleArray(p.size).also { c -> for (i in 1 until p.size) c[i] = c[i - 1] + Geo.distance(p[i - 1], p[i]) }
        val length get() = cum.last()

        fun at(m: Double): LatLon {
            if (m <= 0) return p.first()
            if (m >= length) return p.last()
            var i = java.util.Arrays.binarySearch(cum, m)
            if (i >= 0) return p[i]
            i = -i - 1
            val d = cum[i] - cum[i - 1]
            val f = if (d > 0) (m - cum[i - 1]) / d else 0.0
            return LatLon(p[i - 1].lat + (p[i].lat - p[i - 1].lat) * f, p[i - 1].lon + (p[i].lon - p[i - 1].lon) * f)
        }

        /** Góc đổi hướng tại quãng [m] (độ, dương = phải), nhìn [span] mét trước và sau. */
        fun angle(m: Double, span: Double = 25.0): Double {
            val a = at(m - span); val o = at(m); val b = at(m + span)
            if (a == o || b == o) return 0.0
            return Geo.normalize(Geo.bearing(o, b) - Geo.bearing(a, o))
        }

        /** Mọi khúc cua cùng chiều [sign] quanh quãng [m]: (vị trí, góc), mỗi khúc một điểm. */
        fun bends(m: Double, sign: Int, reach: Double): List<Pair<Double, Double>> {
            val min = if (abs(sign) == 1) 12.0 else 30.0
            val s = if (sign > 0) 1 else -1
            val xs = ArrayList<Double>()
            var d = -reach
            while (d <= reach) { xs += m + d; d += 4.0 }
            for (c in cum) if (abs(c - m) <= reach) xs += c
            // Nhìn cả gần (10 m) lẫn xa (25 m): hai khúc sát nhau thì nhìn xa sẽ bị lẫn
            val all = xs.filter { it >= 1 && it <= length - 1 }
                .map { x -> x to maxOf(angle(x, 10.0) * s, angle(x) * s) }.filter { it.second >= min }.sortedByDescending { minOf(it.second, 90.0) + (if (it.first in cumSet) 5 else 0) }
            val out = ArrayList<Pair<Double, Double>>()
            for (p in all) if (out.none { abs(it.first - p.first) < 12 }) out += p
            return out
        }

        private val cumSet: Set<Double> by lazy { cum.toHashSet() }

        /** Khúc cua cùng chiều [sign] gần quãng [m] nhất (trong [reach] mét); null nếu không có. */
        fun bend(m: Double, sign: Int, reach: Double): Double? {
            val min = if (abs(sign) == 1) 12.0 else 30.0
            var best: Double? = null
            var top = 0.0
            fun tryAt(x: Double) {
                if (x < 1 || x > length - 1) return
                val g = angle(x) * (if (sign > 0) 1 else -1)
                if (g < min) return
                val s = minOf(g, 90.0) - abs(x - m) * 0.5
                if (best == null || s > top) { best = x; top = s }
            }
            var d = -reach
            while (d <= reach) { tryAt(m + d); d += 4.0 }
            // Đỉnh góc nằm đúng ở điểm của nét đường
            for (c in cum) if (abs(c - m) <= reach) tryAt(c)
            return best
        }
    }

    private val EXIT = Regex("""(?:loi ra|loi re|exit)\D{0,10}(\d+)""")
}
