package com.jun.bandnav

/** Những gì cần vẽ cho một ngã rẽ. */
class TurnScene(
    /** Tâm ảnh: ngã rẽ (đã khớp vào nút giao nếu tìm được). */
    val junction: LatLon,
    /** Hướng "lên trên" của ảnh = hướng đang đi. */
    val viewBearing: Double,
    val roads: List<Road>,
    /** Đoạn đường đang đi tới ngã rẽ, kết thúc tại junction. */
    val incoming: List<LatLon>,
    /** Đoạn đường sau khi rẽ, bắt đầu tại junction. null = không xác định được. */
    val outgoing: List<LatLon>?,
    /** true nếu đã khớp được vào nút giao thật trên bản đồ. */
    val snapped: Boolean,
    /** Đoạn chạy trong vòng xoay (từ chỗ vào tới lối ra), null nếu không phải vòng xoay. */
    val ring: List<LatLon>? = null,
    /** Chế độ còn xa: junction = vị trí hiện tại, outgoing = đường phía trước, không có ngã rẽ. */
    val ahead: Boolean = false,
    /** true nếu ngã rẽ tìm theo tên đường Google Maps báo. */
    val byName: Boolean = false,
    /** Vị trí thật của mình (đã bám vào đường); có thì incoming là đường đi thật từ mình tới ngã rẽ. */
    val me: LatLon? = null,
    /** true nếu lấy từ lộ trình chia sẻ từ Google Maps. */
    val fromTrip: Boolean = false,
    /** Điểm đến (vẽ cờ nếu nằm trong khung hình). */
    val dest: LatLon? = null,
    /** Bước kế tiếp tìm được trên lộ trình (khi Google Maps không ghi "Sau đó"). */
    val nextManeuver: String? = null,
) {
    /** Toàn bộ lộ trình để tô màu: tới ngã rẽ → (vòng xoay) → sau khi rẽ. */
    fun routeLine(): List<LatLon> = incoming + (ring ?: emptyList()) + (outgoing ?: emptyList())
}

object TurnPlanner {
    private const val SNAP_RADIUS_M = 90.0
    private const val INCOMING_LEN_M = 320.0
    private const val OUTGOING_LEN_M = 130.0
    private const val PROBE_M = 25.0

    private class Branch(val path: List<LatLon>, val bearing: Double)

    /**
     * @param estimate vị trí ước tính của ngã rẽ (vị trí hiện tại + hướng đi × khoảng cách)
     * @param travelBearing hướng đang đi, null nếu không biết
     */
    fun plan(roads: List<Road>, estimate: LatLon, travelBearing: Double?, maneuver: String, exitNo: Int? = null): TurnScene {
        val travel = travelBearing ?: 0.0
        if (maneuver == Maneuver.ROUNDABOUT && travelBearing != null) {
            roundabout(roads, estimate, travel, exitNo ?: 1)?.let { return it }
        }
        val desired = Maneuver.angle(maneuver)?.let { Geo.norm360(travel + it) }

        // Đếm số lần mỗi nút xuất hiện để tìm nút giao (điểm chung của >= 2 đường).
        val occ = HashMap<Long, MutableList<Pair<Int, Int>>>()
        roads.forEachIndexed { r, road ->
            road.nodes.forEachIndexed { i, id -> occ.getOrPut(id) { ArrayList(2) }.add(r to i) }
        }

        var best: Triple<LatLon, List<Branch>, Double>? = null
        for ((_, list) in occ) {
            if (list.size < 2) continue
            val (r0, i0) = list[0]
            val p = roads[r0].points[i0]
            val d = Geo.distance(p, estimate)
            if (d > SNAP_RADIUS_M) continue
            val branches = list.flatMap { (r, i) -> branchesAt(roads[r], i) }
            if (branches.size < 3) continue
            // Ưu tiên nút giao có nhánh đi ngược về phía mình (tức là mình đang đi trên con đường đó).
            var score = d
            if (travelBearing != null) {
                val back = branches.minOf { Geo.angleDiff(it.bearing, travel + 180) }
                score += if (back < 40) 0.0 else 60.0
                if (desired != null) {
                    val turn = branches.minOf { Geo.angleDiff(it.bearing, desired) }
                    score += turn * 0.3
                }
            }
            if (best == null || score < best.third) best = Triple(p, branches, score)
        }

        val chosen = best
        if (chosen == null) {
            return synthetic(roads, estimate, travel, desired)
        }
        val (j, branches, _) = chosen
        val incomingBranch = if (travelBearing != null) {
            branches.minByOrNull { Geo.angleDiff(it.bearing, travel + 180) }
        } else null
        val incoming = incomingBranch?.let { walk(it.path, INCOMING_LEN_M).reversed() }
            ?: listOf(Geo.destination(j, travel + 180, INCOMING_LEN_M), j)

        val outgoing = desired?.let { want ->
            val pool = if (maneuver == Maneuver.UTURN) branches else branches.filter { it !== incomingBranch }
            pool.minByOrNull { Geo.angleDiff(it.bearing, want) }
                ?.takeIf { Geo.angleDiff(it.bearing, want) < 70 }
                ?.let { walk(it.path, OUTGOING_LEN_M) }
                ?: listOf(j, Geo.destination(j, want, OUTGOING_LEN_M))
        }
        return TurnScene(j, travel, roads, incoming, outgoing, snapped = true)
    }

    private fun synthetic(roads: List<Road>, j: LatLon, travel: Double, desired: Double?): TurnScene {
        val incoming = listOf(Geo.destination(j, travel + 180, INCOMING_LEN_M), j)
        val outgoing = desired?.let { listOf(j, Geo.destination(j, it, OUTGOING_LEN_M)) }
        return TurnScene(j, travel, roads, incoming, outgoing, snapped = false)
    }

    // ---------------------------------------------------------------- Tìm ngã rẽ theo tên đường

    /** Chuẩn hoá tên để so: bỏ dấu, chữ thường, bỏ tiền tố "đường", "đ.". */
    private fun normName(n: String): String {
        var s = fold(n).replace(Regex("""[^a-z0-9 ]"""), " ").replace(Regex("""\s+"""), " ").trim()
        s = s.removePrefix("duong ").removePrefix("d ").trim()
        return s
    }

    private fun nameMatch(roadName: String, want: List<String>): Boolean {
        val r = normName(roadName)
        if (r.isEmpty()) return false
        return want.any { w -> w == r || (w.length >= 4 && (r.contains(w) || w.contains(r) && r.length >= 4)) }
    }

    /**
     * Tìm ngã rẽ bằng tên đường Google Maps báo: chỗ đường mang tên đó giao với đường khác,
     * cách mình gần đúng [distM] mét. Không cần hướng đi nên đứng yên vẫn đúng.
     * @return null nếu không tìm được đường nào khớp tên.
     */
    fun planByName(
        roads: List<Road>, here: LatLon, distM: Double?, maneuver: String, names: List<String>, exitNo: Int? = null,
        /** Độ dài đoạn vẽ sau khi rẽ. */
        outLen: Double = OUTGOING_LEN_M,
    ): TurnScene? {
        val want = names.map { normName(it) }.filter { it.length >= 2 }
        if (want.isEmpty()) return null
        val targets = roads.filter { r -> !r.roundabout && r.name?.let { nameMatch(it, want) } == true }.toHashSet()
        val nodeIndex = buildNodeIndex(roads)

        // Vòng xoay: tìm vòng xoay có lối ra vào đường mang tên đó, ở khoảng cách hợp lý
        if (maneuver == Maneuver.ROUNDABOUT) {
            val ring = roads.filter { it.roundabout }.minByOrNull { r ->
                val d = r.points.minOf { Geo.distance(it, here) }
                if (distM != null) kotlin.math.abs(d - distM) else d
            }
            if (ring != null) {
                val p = ring.points.minBy { Geo.distance(it, here) }
                roundabout(roads, p, Geo.bearing(here, p), exitNo ?: 1)?.let { return it }
            }
        }
        if (targets.isEmpty()) return null

        // Đường đi thật từ mình qua mạng đường (không xét đường một chiều)
        val graph = RoadGraph(roads)
        val start = graph.snap(here, 60.0)
        val maxDist = (distM ?: 800.0) * 1.8 + 250
        val search = start?.let { graph.dijkstra(it, maxDist) }

        // Ứng viên: nút trên đường đích có nối với đường khác
        var bestNode: Long? = null
        var bestPos: LatLon? = null
        var bestErr = Double.MAX_VALUE
        for (t in targets) {
            for (i in t.nodes.indices) {
                val node = t.nodes[i]
                val others = nodeIndex[node].orEmpty().filter { (r, _) -> r !in targets }
                if (others.isEmpty()) continue
                val pos = t.points[i]
                val gd = search?.dist?.get(node)
                val err = if (gd != null) {
                    // Có đường đi: so quãng đường thực với số mét Google Maps báo
                    if (distM != null) kotlin.math.abs(gd - distM) else gd
                } else {
                    // Không có đường đi (thiếu dữ liệu): so đường chim bay, phạt thêm
                    val d = Geo.distance(here, pos)
                    if (distM != null && (d > distM * 1.6 + 120 || d < distM * 0.4 - 60)) continue
                    (if (distM != null) kotlin.math.abs(d * 1.1 - distM) else d) + 150
                }
                val penalty = others.minOf { it.first.rank } * 5.0
                if (err + penalty < bestErr) { bestErr = err + penalty; bestNode = node; bestPos = pos }
            }
        }
        val node = bestNode ?: return null
        val j = bestPos!!

        val all = nodeIndex[node].orEmpty().flatMap { (r, i) -> branchesAt(r, i).map { r to it } }
        val path = search?.pathTo(node)
        val incoming: List<LatLon>
        val heading: Double
        if (path != null && path.size >= 2) {
            incoming = path
            val back = pointAlong(path.reversed(), 25.0)
            heading = Geo.bearing(back, j)
        } else {
            // Đường tới: nhánh không thuộc đường đích, hướng về phía mình
            val toMe = Geo.bearing(j, here)
            val inPair = all.filter { it.first !in targets }.minByOrNull { Geo.angleDiff(it.second.bearing, toMe) }
                ?: return null
            incoming = walk(inPair.second.path, INCOMING_LEN_M).reversed()
            heading = (inPair.second.bearing + 180) % 360
        }
        // Đường sau khi rẽ: nhánh của đường đích, đúng chiều rẽ
        val desired = Maneuver.angle(maneuver)
        val outPair = all.filter { it.first in targets }.minByOrNull { (_, br) ->
            val rel = Geo.normalize(br.bearing - heading)
            if (desired == null) kotlin.math.abs(rel) else kotlin.math.abs(rel - desired)
        }
        val outgoing = outPair?.let { walk(it.second.path, outLen) }
        val me = if (path != null && path.size >= 2) path.first() else null
        return TurnScene(j, heading, roads, incoming, outgoing, snapped = true, byName = true, me = me)
    }

    // ---------------------------------------------------------------- Còn xa: đi tiếp theo đường đang chạy

    private const val AHEAD_LEN_M = 520.0

    /** Bám vào con đường dưới vị trí hiện tại rồi đi tiếp theo hướng đang chạy. */
    fun ahead(roads: List<Road>, here: LatLon, travel: Double?): TurnScene {
        val bearing = travel ?: 0.0
        var best: Triple<Road, Int, LatLon>? = null   // đường, chỉ số đoạn, điểm chiếu
        var bestScore = Double.MAX_VALUE
        var forward = true
        for (road in roads) {
            for (i in 0 until road.points.size - 1) {
                val a = road.points[i]
                val b = road.points[i + 1]
                val p = project(here, a, b)
                val d = Geo.distance(here, p)
                if (d > 45) continue
                val segB = Geo.bearing(a, b)
                val fw = Geo.angleDiff(segB, bearing)
                val bw = Geo.angleDiff(segB + 180, bearing)
                val ang = if (travel == null) 0.0 else minOf(fw, bw)
                if (ang > 50) continue
                val score = d + ang * 0.6 + road.rank * 3
                if (score < bestScore) {
                    bestScore = score; best = Triple(road, i, p); forward = travel == null || fw <= bw
                }
            }
        }
        val b = best ?: return TurnScene(here, bearing, roads, emptyList(), null, snapped = false, ahead = true)
        val (road, seg, p) = b
        val path = ArrayList<LatLon>()
        path.add(p)
        val nodeIndex = buildNodeIndex(roads)
        var cur = road
        var idx = if (forward) seg + 1 else seg
        var dir = if (forward) 1 else -1
        var len = 0.0
        var heading = bearing
        var guard = 0
        while (len < AHEAD_LEN_M && guard++ < 400) {
            val next = cur.points[idx]
            len += Geo.distance(path.last(), next)
            if (Geo.distance(path.last(), next) > 1) heading = Geo.bearing(path.last(), next)
            path.add(next)
            val nidx = idx + dir
            if (nidx in cur.points.indices) { idx = nidx; continue }
            // Hết đoạn đường: đi tiếp sang đường nối ở nút cuối, nhánh thẳng hướng nhất
            val node = cur.nodes[idx]
            var pick: Triple<Road, Int, Int>? = null
            var pickAng = 50.0
            for ((r, i) in nodeIndex[node].orEmpty()) {
                if (r === cur) continue
                for (d in intArrayOf(1, -1)) {
                    val j = i + d
                    if (j !in r.points.indices) continue
                    val ang = Geo.angleDiff(Geo.bearing(r.points[i], r.points[j]), heading)
                    if (ang < pickAng) { pickAng = ang; pick = Triple(r, j, d) }
                }
            }
            val (r, j, d) = pick ?: break
            cur = r; idx = j; dir = d
        }
        return TurnScene(here, bearing, roads, emptyList(), path, snapped = true, ahead = true)
    }

    private fun project(p: LatLon, a: LatLon, b: LatLon): LatLon {
        val (ax, ay) = Geo.toLocal(p, a)
        val (bx, by) = Geo.toLocal(p, b)
        val dx = bx - ax
        val dy = by - ay
        val l2 = dx * dx + dy * dy
        val t = if (l2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / l2).coerceIn(0.0, 1.0)
        return LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
    }

    private fun buildNodeIndex(roads: List<Road>): Map<Long, List<Pair<Road, Int>>> {
        val m = HashMap<Long, MutableList<Pair<Road, Int>>>()
        for (r in roads) r.nodes.forEachIndexed { i, id -> m.getOrPut(id) { ArrayList(2) }.add(r to i) }
        return m
    }

    // ---------------------------------------------------------------- Vòng xoay

    /**
     * Đi vào vòng xoay từ hướng đang chạy, chạy theo chiều vẽ của đường vòng (OSM vẽ theo chiều xe chạy),
     * đếm các lối ra (nút nối với đường không thuộc vòng xoay) tới lối thứ [exitNo], rồi đi ra theo đường đó.
     */
    private fun roundabout(roads: List<Road>, estimate: LatLon, travel: Double, exitNo: Int): TurnScene? {
        val ringRoads = roads.filter { it.roundabout && it.points.any { p -> Geo.distance(p, estimate) < 160 } }
        if (ringRoads.isEmpty()) return null
        val nodeIndex = buildNodeIndex(roads)
        // Cạnh có hướng trong vòng xoay: node -> (node kế, toạ độ kế)
        val nextOf = HashMap<Long, Pair<Long, LatLon>>()
        val posOf = HashMap<Long, LatLon>()
        for (r in ringRoads) {
            for (i in r.nodes.indices) {
                posOf[r.nodes[i]] = r.points[i]
                if (i + 1 < r.nodes.size) nextOf[r.nodes[i]] = r.nodes[i + 1] to r.points[i + 1]
            }
        }
        fun isExit(node: Long) = nodeIndex[node].orEmpty().any { (r, _) -> !r.roundabout }
        // Chỗ vào: nút vòng xoay có đường ngoài nối vào, nằm phía mình tới (gần điểm trước vòng xoay theo hướng đi)
        val approach = Geo.destination(estimate, travel + 180, 40.0)
        val entry = posOf.keys.filter { isExit(it) }.minByOrNull { Geo.distance(posOf[it]!!, approach) } ?: return null
        val ringPath = ArrayList<LatLon>()
        ringPath.add(posOf[entry]!!)
        var node = entry
        var count = 0
        var exitNode: Long? = null
        var guard = 0
        while (guard++ < 500) {
            val (n, p) = nextOf[node] ?: break
            ringPath.add(p)
            node = n
            if (node == entry) break
            if (isExit(node)) {
                count++
                if (count == exitNo) { exitNode = node; break }
            }
        }
        val ex = exitNode ?: return null
        // Đường đi ra: nhánh của đường ngoài tại nút lối ra, hướng ra xa tâm vòng xoay
        val center = LatLon(ringPath.map { it.lat }.average(), ringPath.map { it.lon }.average())
        var outPath: List<LatLon>? = null
        var far = -1.0
        for ((r, i) in nodeIndex[ex].orEmpty()) {
            if (r.roundabout) continue
            for (br in branchesAt(r, i)) {
                val w = walk(br.path, OUTGOING_LEN_M)
                val dist = Geo.distance(w.last(), center)
                if (dist > far) { far = dist; outPath = w }
            }
        }
        // Đường đi vào: nhánh ngoài tại chỗ vào, đi ngược ra phía mình
        var inPath: List<LatLon>? = null
        var bestAng = 360.0
        for ((r, i) in nodeIndex[entry].orEmpty()) {
            if (r.roundabout) continue
            for (br in branchesAt(r, i)) {
                val ang = Geo.angleDiff(br.bearing, travel + 180)
                if (ang < bestAng) { bestAng = ang; inPath = walk(br.path, INCOMING_LEN_M).reversed() }
            }
        }
        val incoming = inPath ?: listOf(Geo.destination(posOf[entry]!!, travel + 180, INCOMING_LEN_M), posOf[entry]!!)
        return TurnScene(center, travel, roads, incoming, outPath, snapped = true, ring = ringPath)
    }

    /** Các nhánh đi ra từ điểm thứ i của một con đường (tối đa 2: về trước và về sau). */
    private fun branchesAt(road: Road, i: Int): List<Branch> {
        val out = ArrayList<Branch>(2)
        if (i < road.points.size - 1) {
            val path = road.points.subList(i, road.points.size)
            out.add(Branch(path, Geo.bearing(path[0], pointAlong(path, PROBE_M))))
        }
        if (i > 0) {
            val path = road.points.subList(0, i + 1).reversed()
            out.add(Branch(path, Geo.bearing(path[0], pointAlong(path, PROBE_M))))
        }
        return out
    }

    private fun pointAlong(path: List<LatLon>, meters: Double): LatLon {
        val w = walk(path, meters)
        return w.last()
    }

    /** Đi dọc `path` từ điểm đầu, dừng khi đủ `meters`. */
    fun walk(path: List<LatLon>, meters: Double): List<LatLon> {
        if (path.isEmpty()) return path
        val out = ArrayList<LatLon>()
        out.add(path[0])
        var left = meters
        for (k in 1 until path.size) {
            val a = path[k - 1]
            val b = path[k]
            val seg = Geo.distance(a, b)
            if (seg >= left) {
                if (seg > 0) {
                    val t = left / seg
                    out.add(LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t))
                }
                return out
            }
            out.add(b)
            left -= seg
        }
        return out
    }
}
