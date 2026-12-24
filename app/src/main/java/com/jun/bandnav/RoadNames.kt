package com.jun.bandnav

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Dịch vụ tìm đường có lúc trả về bước rẽ mà không ghi tên đường.
 * Lấy tên từ dữ liệu bản đồ: con đường mà lộ trình chạy lên ngay sau chỗ rẽ.
 */
object RoadNames {
    /** Bước cần tìm tên (đến nơi và vòng xoay thì không). */
    fun missing(t: TripRoute): List<NavStep> =
        t.steps.filter { it.street.isNullOrBlank() && it.maneuver != Maneuver.ARRIVE && it.maneuver != Maneuver.ROUNDABOUT }

    /** Tên đường ngay sau chỗ rẽ [s], null nếu bản đồ không ghi tên hoặc không chắc. */
    fun find(t: TripRoute, s: NavStep, roads: List<Road>): String? {
        val next = t.steps.firstOrNull { it.along > s.along + 1 }?.along ?: t.length
        val to = minOf(s.along + 90, next - 4, t.length)
        // Bỏ khúc sát ngã rẽ: còn nằm trên đường cũ
        val from = s.along + minOf(14.0, (to - s.along) * 0.5)
        if (to - from < 4) return null
        val votes = HashMap<String?, Int>()
        var n = 0
        for (i in 0..8) {
            val m = from + (to - from) * i / 8
            votes.merge(nameAt(t.pointAt(m), t.headingAt(m), roads), 1, Int::plus)
            n++
        }
        val (name, count) = votes.maxByOrNull { it.value } ?: return null
        if (name == null || count * 2 <= n) return null
        // Trùng tên đường đang đi mà vẫn báo rẽ: dễ là bám nhầm đường cũ chạy song song
        val before = nameAt(t.pointAt(s.along - 25), t.headingAt(s.along - 25), roads)
        return name.takeIf { before == null || fold(it) != fold(before) }
    }

    /** Tên con đường gần nhất chạy cùng hướng [heading] (hai chiều như nhau) trong 18 m. */
    private fun nameAt(p: LatLon, heading: Double, roads: List<Road>): String? {
        var best: Road? = null
        var top = 18.0
        for (r in roads) for (i in 1 until r.points.size) {
            val (ax, ay) = Geo.toLocal(p, r.points[i - 1])
            val (bx, by) = Geo.toLocal(p, r.points[i])
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            if (len2 < 1e-6) continue
            val f = ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
            val off = hypot(ax + dx * f, ay + dy * f)
            if (off >= top) continue
            val turn = abs(Geo.normalize(Geo.bearing(r.points[i - 1], r.points[i]) - heading))
            if (minOf(turn, 180 - turn) > 28) continue
            top = off; best = r
        }
        return best?.name
    }

    /** Điền tên cho các bước còn thiếu. Đọc ô bản đồ đã tải sẵn nên thường không tốn mạng. */
    fun fill(t: TripRoute, log: (String) -> Unit) {
        val todo = missing(t)
        if (todo.isEmpty()) return
        val out = HashMap<NavStep, String>()
        var bad = 0
        for (s in todo) {
            try { find(t, s, MapTiles.roadsAround(t.pointAt(s.along), 200))?.let { out[s] = it; t.names = HashMap(out) } } catch (e: Exception) { bad++ }
        }
        log("Tên đường: ${todo.size} chỗ rẽ ${t.source} không ghi tên, lấy được từ bản đồ: " +
            (if (out.isEmpty()) "không có" else todo.mapNotNull { out[it] }.joinToString(", ")) + (if (bad > 0) " (lỗi tải $bad)" else ""))
    }
}
