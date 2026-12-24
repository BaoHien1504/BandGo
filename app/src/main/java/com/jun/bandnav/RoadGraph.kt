package com.jun.bandnav

import java.util.PriorityQueue

/**
 * Mạng đường để tìm đường đi ngắn nhất từ chỗ mình tới ngã rẽ (Dijkstra), dùng để:
 *  - chọn ngã rẽ theo quãng đường thực (khớp số mét Google Maps báo),
 *  - tô lộ trình liền từ chỗ mình tới ngã rẽ.
 * Không xét đường một chiều (dữ liệu ô bản đồ không có), nên có thể khác lộ trình của Google ở vài chỗ.
 */
class RoadGraph(roads: List<Road>) {
    private val pos = HashMap<Long, LatLon>()
    private val adj = HashMap<Long, MutableList<Pair<Long, Double>>>()

    init {
        for (r in roads) {
            for (i in r.nodes.indices) {
                pos[r.nodes[i]] = r.points[i]
                if (i > 0) link(r.nodes[i - 1], r.nodes[i], Geo.distance(r.points[i - 1], r.points[i]))
            }
        }
    }

    private fun link(a: Long, b: Long, d: Double) {
        if (a == b) return
        adj.getOrPut(a) { ArrayList(3) }.add(b to d)
        adj.getOrPut(b) { ArrayList(3) }.add(a to d)
    }

    /** Điểm bắt đầu: vị trí đã bám vào đoạn đường gần nhất, nối tới hai đầu đoạn. */
    class Start(val point: LatLon, val a: Long, val da: Double, val b: Long, val db: Double)

    fun snap(p: LatLon, maxM: Double): Start? {
        var best: Start? = null
        var bestD = maxM
        for ((a, list) in adj) {
            val pa = pos[a] ?: continue
            for ((b, _) in list) {
                if (b < a) continue
                val pb = pos[b] ?: continue
                val (q, t) = project(p, pa, pb)
                val d = Geo.distance(p, q)
                if (d < bestD) {
                    bestD = d
                    val len = Geo.distance(pa, pb)
                    best = Start(q, a, len * t, b, len * (1 - t))
                }
            }
        }
        return best
    }

    class Search(val start: Start, val dist: Map<Long, Double>, private val prev: Map<Long, Long>, private val pos: Map<Long, LatLon>) {
        /** Đường đi từ chỗ mình (đã bám đường) tới nút, null nếu không tới được. */
        fun pathTo(node: Long): List<LatLon>? {
            if (node !in dist) return null
            val out = ArrayList<LatLon>()
            var n: Long? = node
            var guard = 0
            while (n != null && n != START && guard++ < 10_000) {
                out.add(pos[n] ?: return null)
                n = prev[n]
            }
            out.add(start.point)
            out.reverse()
            return out
        }
    }

    fun dijkstra(s: Start, maxM: Double): Search {
        val dist = HashMap<Long, Double>()
        val prev = HashMap<Long, Long>()
        val pq = PriorityQueue<Pair<Double, Long>>(compareBy { it.first })
        dist[s.a] = s.da; prev[s.a] = START; pq.add(s.da to s.a)
        if ((dist[s.b] ?: Double.MAX_VALUE) > s.db) { dist[s.b] = s.db; prev[s.b] = START; pq.add(s.db to s.b) }
        while (pq.isNotEmpty()) {
            val (d, n) = pq.poll()!!
            if (d > (dist[n] ?: Double.MAX_VALUE) || d > maxM) continue
            for ((m, w) in adj[n].orEmpty()) {
                val nd = d + w
                if (nd < (dist[m] ?: Double.MAX_VALUE)) {
                    dist[m] = nd; prev[m] = n; pq.add(nd to m)
                }
            }
        }
        return Search(s, dist, prev, pos)
    }

    private fun project(p: LatLon, a: LatLon, b: LatLon): Pair<LatLon, Double> {
        val (ax, ay) = Geo.toLocal(p, a)
        val (bx, by) = Geo.toLocal(p, b)
        val dx = bx - ax
        val dy = by - ay
        val l2 = dx * dx + dy * dy
        val t = if (l2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / l2).coerceIn(0.0, 1.0)
        return LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t) to t
    }

    private companion object {
        const val START = Long.MIN_VALUE
    }
}
