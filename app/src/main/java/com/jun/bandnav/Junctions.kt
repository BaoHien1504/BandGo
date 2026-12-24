package com.jun.bandnav

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Hình dạng thật của một ngã rẽ. Mọi góc tính theo hướng đang đi: 0 = thẳng, dương = bên phải, 180 = quay lại.
 * [branches] gồm các nhánh khác, không kể nhánh đang đi tới và nhánh sẽ đi ra ([turnDeg]).
 */
class JunctionShape(val turnDeg: Double, val branches: List<Double>, val ring: Boolean) {
    /** Ngã mấy, kể cả nhánh đang đi tới. */
    val ways: Int get() = branches.size + 2
}

/** Đọc hình ngã rẽ từ lộ trình và bản đồ, cho màn hình HUD (chỉ khi BandGo tự dẫn đường). */
object Junctions {
    /** Từ chừng này nhánh thì vẽ hình thật; ít hơn thì hình mẫu ngã ba, ngã tư đã đủ rõ. */
    const val MIN_WAYS = 5
    private const val MAX_WAYS = 9
    /** Hai nhánh gần hướng nhau hơn mức này coi là một (hai chiều của đường đôi). */
    private const val MERGE_DEG = 25.0

    /** Các kiểu rẽ có thể vẽ theo góc thật. */
    private val TURNS = setOf(
        Maneuver.LEFT, Maneuver.RIGHT, Maneuver.SLIGHT_LEFT, Maneuver.SLIGHT_RIGHT, Maneuver.SHARP_LEFT, Maneuver.SHARP_RIGHT,
    )
    private val SHAPED = TURNS + setOf(Maneuver.STRAIGHT, Maneuver.KEEP_LEFT, Maneuver.KEEP_RIGHT, Maneuver.ROUNDABOUT)

    fun canShape(maneuver: String) = maneuver in SHAPED

    /**
     * Góc rẽ thật tại quãng [m] của lộ trình [t]; null thì dùng mũi tên có sẵn:
     * góc gần đúng kiểu có sẵn rồi, hoặc lộ trình và chỉ dẫn không khớp nhau.
     */
    fun turnDeg(t: TripRoute, m: Double, maneuver: String): Double? {
        if (maneuver !in TURNS) return null
        val usual = Maneuver.angle(maneuver) ?: return null
        // Có ngã rẽ khác ngay sát thì đo ngắn lại để góc không bị lẫn
        val next = t.steps.filter { abs(it.along - m) > 5 }.minOfOrNull { abs(it.along - m) } ?: 1000.0
        val span = (next * 0.7).coerceIn(15.0, 45.0)
        if (m < span || m + span > t.length) return null
        val a = t.turnAngle(m, span)
        if (a * usual <= 0 || abs(a) !in 20.0..128.0 || abs(a - usual) > 50) return null
        return if (abs(a - usual) <= 12) null else a
    }

    /** Hẻm, ngõ có ghi trong tên: trên bản đồ vẫn xếp là đường dân cư nhưng người đi đường không tính là một ngả. */
    private val ALLEY = Regex("""^(hem|ngo|ngach|kiet)\b.*""")
    private fun minor(r: Road) = r.rank > 2 || (r.rank == 2 && r.name != null && ALLEY.matches(fold(r.name).trim()))

    private class Edge(val a: Long, val b: Long)

    /** Đọc hình ngã rẽ tại quãng [m] của lộ trình; null nếu dưới [MIN_WAYS] nhánh hoặc không chắc. */
    fun shape(roads: List<Road>, t: TripRoute, m: Double, maneuver: String): JunctionShape? {
        if (maneuver !in SHAPED) return null
        val at = t.pointAt(m)
        val pos = HashMap<Long, LatLon>()
        val adj = HashMap<Long, MutableSet<Long>>()
        val rank = HashMap<Pair<Long, Long>, Int>()
        for (r in roads) {
            if (minor(r)) continue
            for (i in r.nodes.indices) {
                pos[r.nodes[i]] = r.points[i]
                if (i > 0 && r.nodes[i] != r.nodes[i - 1]) {
                    adj.getOrPut(r.nodes[i]) { HashSet() }.add(r.nodes[i - 1])
                    adj.getOrPut(r.nodes[i - 1]) { HashSet() }.add(r.nodes[i])
                    rank[r.nodes[i] to r.nodes[i - 1]] = r.rank; rank[r.nodes[i - 1] to r.nodes[i]] = r.rank
                }
            }
        }
        val circle = ringAt(at, pos, adj)
        if (circle == null && maneuver == Maneuver.ROUNDABOUT) return null

        val center: LatLon
        val core: Double
        val seed: Long
        if (circle != null) {
            center = circle.center; core = circle.radius + 10; seed = circle.node
        } else {
            val cross = adj.filter { it.value.size >= 3 && Geo.distance(pos[it.key]!!, at) < 28 }.keys
            if (cross.isEmpty()) return null
            seed = cross.minByOrNull { Geo.distance(pos[it]!!, at) }!!
            center = LatLon(cross.map { pos[it]!!.lat }.average(), cross.map { pos[it]!!.lon }.average())
            core = 28.0
        }
        val rim = core + 32
        fun d(n: Long) = Geo.distance(center, pos[n]!!)

        // Chỉ xét các đường nối với nhau ngay tại đây: cầu vượt, hầm chui đi ngang không tính
        val joined = HashSet<Long>()
        val q = ArrayDeque(listOf(seed)); joined += seed
        while (q.isNotEmpty()) for (n in adj[q.removeFirst()].orEmpty()) if (n !in joined && d(n) < rim) { joined += n; q += n }

        // Từ mỗi chỗ đường cắt vành ngoài, lần ngược vào lõi. Cùng một cửa vào lõi là cùng một nhánh
        // (đường nhỏ đâm vào nhánh ở khoảng giữa không thành nhánh riêng): lấy đường lớn nhất, rồi tới đường thẳng nhất
        val doors = HashMap<Pair<Long, Long>, MutableList<Pair<Double, Double>>>()
        for (inner in joined) for (outer in adj[inner].orEmpty()) {
            if (d(outer) < rim) continue
            val far = Geo.bearing(center, cut(center, pos[inner]!!, pos[outer]!!, rim))
            val door = if (d(inner) < core) Edge(inner, outer) else toCore(inner, adj, pos, center, core, rim) ?: continue
            val near = Geo.bearing(center, cut(center, pos[door.a]!!, pos[door.b]!!, core))
            doors.getOrPut(door.a to door.b) { ArrayList() }.add(far to Geo.angleDiff(far, near) + (rank[inner to outer] ?: 2) * 1000)
        }
        val dirs = doors.values.map { l -> l.minByOrNull { it.second }!!.first }.sorted()
        if (dirs.size < MIN_WAYS - 1) return null

        // Lộ trình vào và ra khỏi vành ngoài ở hướng nào
        fun leave(step: Int): Double? {
            var x = m; var inside = false
            while (abs(x - m) < 400) {
                val far = Geo.distance(center, t.pointAt(x)) > rim
                if (!far) inside = true
                if (inside && far) return Geo.bearing(center, t.pointAt(x))
                x += step
                if (x < 0 || x > t.length) return null
            }
            return null
        }
        val back = leave(-3) ?: return null
        val out = leave(3) ?: return null
        val heading = back + 180
        val turn = Geo.normalize(out - heading)

        val groups = merge(dirs.map { Geo.normalize(it - heading) })
        val entry = groups.minByOrNull { Geo.angleDiff(it, 180.0) }?.takeIf { Geo.angleDiff(it, 180.0) < 35 } ?: return null
        val exit = (groups - entry).minByOrNull { Geo.angleDiff(it, turn) }?.takeIf { Geo.angleDiff(it, turn) < 30 } ?: return null
        val shape = JunctionShape(turn, (groups - entry - exit).sorted(), circle != null)
        return shape.takeIf { it.ways in MIN_WAYS..MAX_WAYS }
    }

    private class Ring(val center: LatLon, val radius: Double, val node: Long)

    /**
     * Vòng xoay mà lộ trình chạy men theo tại [at]. Bản đồ thường chia vòng thành nhiều đoạn nên không dựa vào nhãn:
     * đi men theo từng ô khép kín quanh đó, ô nào tròn và vừa cỡ thì là vòng xoay.
     */
    private fun ringAt(at: LatLon, pos: Map<Long, LatLon>, adj: Map<Long, Set<Long>>): Ring? {
        var best: Ring? = null; var bestOff = 25.0
        val done = HashSet<Pair<Long, Long>>()
        for ((n, near) in adj) {
            if (Geo.distance(pos[n]!!, at) > 45) continue
            for (first in near) {
                if (n to first in done) continue
                val loop = ArrayList<Long>(); loop += n
                var a = n; var b = first; var len = 0.0; var closed = false
                while (loop.size < 90 && len < 330) {
                    done += a to b
                    len += Geo.distance(pos[a]!!, pos[b]!!)
                    if (b == n) { closed = true; break }
                    loop += b
                    // Luôn quẹo gắt nhất về một phía để men theo đúng một ô
                    val back = Geo.bearing(pos[b]!!, pos[a]!!)
                    val c = adj[b]!!.filter { it != a }.minByOrNull { Geo.norm360(Geo.bearing(pos[b]!!, pos[it]!!) - back) } ?: break
                    a = b; b = c
                }
                if (!closed || loop.size < 7 || loop.toSet().size != loop.size) continue
                val xy = loop.map { Geo.toLocal(at, pos[it]!!) }
                // Trọng tâm theo diện tích: điểm trên vòng không rải đều
                var area = 0.0; var cx = 0.0; var cy = 0.0
                for (i in xy.indices) {
                    val (x1, y1) = xy[i]; val (x2, y2) = xy[(i + 1) % xy.size]
                    val k = x1 * y2 - x2 * y1
                    area += k; cx += (x1 + x2) * k; cy += (y1 + y2) * k
                }
                if (abs(area) < 100) continue
                cx /= 3 * area; cy /= 3 * area
                val rs = xy.map { hypot(it.first - cx, it.second - cy) }
                val rad = rs.average()
                // Độ tròn: hình tròn = 1, vòng bầu dục khoảng 0,92, ô vuông 0,79
                val round = 2 * Math.PI * abs(area) / (len * len)
                if (rad !in 7.0..45.0 || round < 0.86) continue
                val off = abs(hypot(cx, cy) - rad)
                if (off < bestOff) {
                    bestOff = off
                    val d = hypot(cx, cy)
                    val o = if (d < 0.01) at else Geo.destination(at, Math.toDegrees(kotlin.math.atan2(cx, cy)), d)
                    best = Ring(o, rad, n)
                }
            }
        }
        return best
    }

    /** Đi từ nút [from] trong vành ngoài tới lõi theo đường ngắn nhất; trả về cạnh cắt vào lõi (trong, ngoài). */
    private fun toCore(from: Long, adj: Map<Long, Set<Long>>, pos: Map<Long, LatLon>, c: LatLon, core: Double, rim: Double): Edge? {
        val best = HashMap<Long, Double>()
        val q = java.util.PriorityQueue<Pair<Long, Double>>(compareBy { it.second })
        q.add(from to 0.0); best[from] = 0.0
        while (true) {
            val (n, len) = q.poll() ?: return null
            if (len > best[n]!!) continue
            // Lõi gần nhất kể từ nút này
            adj[n].orEmpty().filter { Geo.distance(c, pos[it]!!) < core }.minByOrNull { Geo.distance(pos[n]!!, pos[it]!!) }?.let { return Edge(it, n) }
            for (k in adj[n].orEmpty()) {
                if (Geo.distance(c, pos[k]!!) >= rim) continue
                val l = len + Geo.distance(pos[n]!!, pos[k]!!)
                if (l < (rim - core) * 2 && l < (best[k] ?: Double.MAX_VALUE)) { best[k] = l; q.add(k to l) }
            }
        }
    }

    /** Điểm trên đoạn [a]-[b] cách tâm [c] đúng [r] mét (a ở trong, b ở ngoài). */
    private fun cut(c: LatLon, a: LatLon, b: LatLon, r: Double): LatLon {
        val (ax, ay) = Geo.toLocal(c, a); val (bx, by) = Geo.toLocal(c, b)
        var lo = 0.0; var hi = 1.0
        repeat(20) { val k = (lo + hi) / 2; if (hypot(ax + (bx - ax) * k, ay + (by - ay) * k) < r) lo = k else hi = k }
        return LatLon(a.lat + (b.lat - a.lat) * lo, a.lon + (b.lon - a.lon) * lo)
    }

    /** Gộp các hướng sát nhau (hai chiều của một đường đôi). */
    private fun merge(dirs: List<Double>): List<Double> {
        val l = dirs.toMutableList()
        while (l.size > 1) {
            var bi = 0; var bj = 1; var bd = 999.0
            for (i in l.indices) for (j in i + 1 until l.size) { val x = Geo.angleDiff(l[i], l[j]); if (x < bd) { bd = x; bi = i; bj = j } }
            if (bd >= MERGE_DEG) break
            val mid = Geo.normalize(l[bi] + Geo.normalize(l[bj] - l[bi]) / 2)
            l.removeAt(bj); l[bi] = mid
        }
        return l
    }
}
