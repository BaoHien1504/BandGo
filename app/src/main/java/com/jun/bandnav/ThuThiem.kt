package com.jun.bandnav

import java.time.Instant
import java.time.ZoneId

/** Hầm Thủ Thiêm (hầm vượt sông Sài Gòn) cấm xe máy 23h–4h mỗi ngày. */
object ThuThiem {
    private val ZONE = ZoneId.of("Asia/Ho_Chi_Minh")
    /** Kinh tuyến giữa sông; quanh đây chỉ có hầm là đường xe chạy qua sông (tâm hầm khoảng 10.7694, 106.7078). */
    private const val LON = 106.7085
    private const val LAT_MIN = 10.7665
    private const val LAT_MAX = 10.7745
    private const val WEST = 106.7050
    private const val EAST = 106.7130

    /** Quãng đường (m) tới chỗ lộ trình qua hầm; null nếu không qua hầm. */
    fun along(t: TripRoute): Double? {
        val p = t.points
        for (i in 0 until p.size - 1) {
            val a = p[i]; val b = p[i + 1]
            if ((a.lon < LON) == (b.lon < LON)) continue
            val f = (LON - a.lon) / (b.lon - a.lon)
            val lat = a.lat + (b.lat - a.lat) * f
            if (lat !in LAT_MIN..LAT_MAX) continue
            val at = t.cum[i] + (t.cum[i + 1] - t.cum[i]) * f
            // Phải đi hẳn từ bờ này sang bờ kia, không chỉ chạy ven sông
            fun reach(dir: Int): Pair<Boolean, Boolean> {
                val q = (0..15).map { t.pointAt((at + dir * it * 100.0).coerceIn(0.0, t.length)) }
                return q.any { it.lon < WEST } to q.any { it.lon > EAST }
            }
            val (bw, be) = reach(-1); val (aw, ae) = reach(1)
            if ((bw && ae) || (be && aw)) return at
        }
        return t.steps.firstOrNull { s ->
            val n = fold(s.street.orEmpty() + " " + s.instruction)
            NAMES.any { n.contains(it) }
        }?.along
    }

    /**
     * Sắp vào hầm và chỗ rẽ kế tiếp [turn] nằm ngay sau khi ra hầm: trong hầm không có GPS nên phải báo từ bây giờ.
     * Mốc đo là giữa hầm: cửa hầm cách đó chừng 600 m.
     */
    fun turnAfterExit(t: TripRoute, along: Double, turn: Double): Boolean {
        val mid = t.thuThiemAlong ?: return false
        return mid - along in 0.0..950.0 && turn - mid in 300.0..1400.0
    }

    private val NAMES = listOf("ham thu thiem", "ham vuot song sai gon", "ham song sai gon")

    fun bannedAt(ms: Long): Boolean = Instant.ofEpochMilli(ms).atZone(ZONE).hour.let { it >= 23 || it < 4 }

    /** Giờ dự kiến qua hầm ("23:41") nếu rơi vào giờ cấm; null nếu không sao. [done]: quãng đã đi. */
    fun bannedPass(t: TripRoute, nowMs: Long, done: Double = 0.0): String? {
        if (t.vehicle == "car") return null
        val at = t.thuThiemAlong ?: return null
        if (at < done || t.length <= 0) return null
        val sec = if (t.durationS > 0) t.durationS * (at - done) / t.length else (at - done) / (25 / 3.6)
        val ms = nowMs + (sec * 1000).toLong()
        if (!bannedAt(ms)) return null
        val z = Instant.ofEpochMilli(ms).atZone(ZONE)
        return "%02d:%02d".format(java.util.Locale.ROOT, z.hour, z.minute)
    }
}
