package com.jun.bandnav

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Lộ trình cả chuyến (nhận từ "Chia sẻ chỉ đường" của Google Maps, tính bằng Goong hoặc OSRM).
 * Có lộ trình thì ngã rẽ nằm ngay trên đường đi, không phải đoán.
 */
class TripRoute(
    val points: List<LatLon>,
    val dest: LatLon,
    val destName: String?,
    /** Điểm dừng giữa đường (nếu có), chưa gồm điểm đến. */
    val via: List<LatLon>,
    /** "bike" (xe máy) hoặc "car". */
    val vehicle: String,
    /** "Vietmap", "Goong", "Valhalla" hoặc "OSRM". */
    val source: String,
    val createdAt: Long,
    /** Các bước rẽ (chỉ có khi lộ trình do app tự xin; dùng cho chế độ tự dẫn đường). */
    rawSteps: List<NavStep> = emptyList(),
    /** Thời gian đi dự kiến cả chuyến (giây), 0 = không rõ. */
    val durationS: Double = 0.0,
) {
    /** Quãng đường cộng dồn tới từng điểm (mét). */
    val cum: DoubleArray = DoubleArray(points.size).also { c ->
        for (i in 1 until points.size) c[i] = c[i - 1] + Geo.distance(points[i - 1], points[i])
    }
    val length: Double get() = if (cum.isEmpty()) 0.0 else cum.last()

    /** Bước rẽ kèm vị trí trên lộ trình (tăng dần). */
    val steps: List<NavStep> = run {
        var last = 0.0
        rawSteps.map { s ->
            val along = if (s.maneuver == Maneuver.ARRIVE) length
            // Đã biết quãng đường thì dùng luôn (tuyến quay lại đường cũ thì chiếu điểm dễ nhầm đoạn)
            else if (s.along > 0) s.along.coerceIn(minOf(last, length), length)
            else locate(s.at, last, tie = 1.5).along.coerceAtLeast(last)
            last = along
            s.copy(along = along)
        }
    }

    /** Tên đường lấy thêm từ bản đồ cho các bước mà dịch vụ không ghi tên (không lưu lại, tính khi dẫn đường). */
    @Volatile var names: Map<NavStep, String> = emptyMap()
    fun streetOf(s: NavStep): String? = s.street?.takeIf { it.isNotBlank() } ?: names[s]

    /** Câu chỉ dẫn. Không biết tên đường thì ghi đường kế tiếp có tên ("Rẽ phải để tới X"). */
    fun instructionOf(s: NavStep): String = s.instruction.ifBlank {
        val base = NavFace.label(s.maneuver).lowercase().replaceFirstChar { it.uppercase() }
        val st = streetOf(s)
        if (st != null) return@ifBlank "$base vào $st"
        val i = steps.indexOf(s)
        val then = if (i < 0) null else steps.drop(i + 1).takeWhile { it.along - s.along <= 600 }.firstNotNullOfOrNull { streetOf(it) }
        if (then != null) "$base để tới $then" else base
    }

    /** Quãng đường tới hầm Thủ Thiêm, null nếu không qua hầm. */
    val thuThiemAlong: Double? by lazy { ThuThiem.along(this) }

    /** Tuyến lấy từ dữ liệu OpenStreetMap (phải ghi nguồn). */
    val fromOsm: Boolean get() = source == "Valhalla" || source == "OSRM"

    /** Bước rẽ kế tiếp sau quãng [along] (bỏ qua bước đã qua quá [passed] mét). */
    fun nextStep(along: Double, passed: Double = 8.0): Int =
        steps.indexOfFirst { it.along > along + passed - 0.001 && (it.along > 1.0 || it.maneuver == Maneuver.ARRIVE) }

    /** Tạo lộ trình mới cùng điểm đến từ kết quả xin đường. */
    fun withRoute(r: Router.Result): TripRoute =
        TripRoute(r.points, dest, destName, via, vehicle, r.source, System.currentTimeMillis(), r.steps, r.durationS)

    /** Vị trí của mình trên lộ trình. */
    class Pos(val along: Double, val off: Double, val point: LatLon)

    /**
     * Chiếu một điểm lên lộ trình.
     * @param hint quãng đã đi lần trước: ưu tiên đoạn phía trước (tránh nhảy sang đoạn quay về gần đó).
     * @param tie chênh nhau dưới mức này (m) thì coi là cùng một chỗ mà lộ trình đi qua nhiều lần
     *   (đi tới rồi quay đầu trên cùng con đường): lấy lượt gần [hint] nhất. Chỉ áp dụng cho lộ trình OSRM.
     */
    fun locate(p: LatLon, hint: Double? = null, tie: Double = 8.0): Pos {
        var best: Pos? = null
        var bestScore = Double.MAX_VALUE
        val osrm = source == "OSRM"
        val slack = if (osrm) tie else 0.0
        val passes = ArrayList<Pair<Double, Pos>>()
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            val (ax, ay) = Geo.toLocal(p, a)
            val (bx, by) = Geo.toLocal(p, b)
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 < 1e-6) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
            val px = ax + dx * t
            val py = ay + dy * t
            val off = hypot(px, py)
            val along = cum[i] + (cum[i + 1] - cum[i]) * t
            val penalty = if (hint != null && along < hint - 150) 120.0 else 0.0
            if (off + penalty < bestScore + slack) {
                val pos = Pos(along, off, LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t))
                if (osrm) passes += (off + penalty) to pos
                if (off + penalty < bestScore) { bestScore = off + penalty; best = pos }
            }
        }
        if (!osrm) return best ?: Pos(0.0, if (points.isEmpty()) 1e9 else Geo.distance(p, points[0]), points.firstOrNull() ?: p)
        // Lượt khác hẳn (cách trên 100 m đường đi), chưa đi qua thì ưu tiên hơn đã đi qua
        val at = hint ?: 0.0
        fun far(x: Pos) = if (x.along >= at - 20) abs(x.along - at) else (at - x.along) * 3
        best?.let { b ->
            passes.filter { it.first <= bestScore + tie && abs(it.second.along - b.along) > 100 && far(it.second) < far(b) }
                .minByOrNull { far(it.second) }?.let { best = it.second }
        }
        return best ?: Pos(0.0, if (points.isEmpty()) 1e9 else Geo.distance(p, points[0]), points.firstOrNull() ?: p)
    }

    fun pointAt(m: Double): LatLon {
        if (points.isEmpty()) return dest
        val x = m.coerceIn(0.0, length)
        var i = cum.binarySearch(x)
        if (i >= 0) return points[i]
        i = -i - 2
        if (i < 0) return points[0]
        if (i >= points.size - 1) return points.last()
        val seg = cum[i + 1] - cum[i]
        val t = if (seg < 1e-6) 0.0 else (x - cum[i]) / seg
        val a = points[i]
        val b = points[i + 1]
        return LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
    }

    /** Phần lộ trình từ quãng [from] tới [to] (mét). */
    fun slice(from: Double, to: Double): List<LatLon> {
        val a = from.coerceIn(0.0, length)
        val b = to.coerceIn(0.0, length)
        if (b <= a) return listOf(pointAt(a))
        val out = ArrayList<LatLon>()
        out += pointAt(a)
        for (i in points.indices) if (cum[i] > a && cum[i] < b) out += points[i]
        out += pointAt(b)
        return out
    }

    /** Hướng đi quanh quãng [m]. */
    fun headingAt(m: Double): Double = Geo.bearing(pointAt(m - 15), pointAt(m + 15)).let {
        if (pointAt(m - 15) == pointAt(m + 15)) 0.0 else it
    }

    /** Góc đổi hướng của lộ trình tại quãng [m] (độ; dương = phải, âm = trái), xét [span] mét trước/sau. */
    fun turnAngle(m: Double, span: Double = 30.0): Double {
        val before = Geo.bearing(pointAt(m - span), pointAt(m))
        val after = Geo.bearing(pointAt(m), pointAt(m + span))
        return Geo.normalize(after - before)
    }

    private fun turnAt(m: Double): Double {
        val before = Geo.bearing(pointAt(m - 25), pointAt(m))
        val after = Geo.bearing(pointAt(m), pointAt(m + 25))
        return Geo.normalize(after - before)
    }

    /**
     * Tìm chỗ rẽ thật trên lộ trình. Google Maps làm tròn số mét ("300 m", "1,2 km"),
     * nên tìm quanh [from] + [d] chỗ đường đổi hướng đúng chiều chỉ dẫn.
     */
    fun findTurn(from: Double, d: Double, maneuver: String): Double {
        val target = (from + d).coerceIn(0.0, length)
        val desired = Maneuver.angle(maneuver) ?: return target
        if (abs(desired) < 30) return target
        val w = (d * 0.2).coerceIn(45.0, 250.0)
        var best = target
        var bestScore = -Double.MAX_VALUE
        val cands = (points.indices).map { cum[it] }.filter { it > from + 5 && it >= target - w && it <= target + w }
        for (c in cands) {
            val rel = turnAt(c)
            val ok = if (abs(desired) >= 170) abs(rel) >= 120 else rel * desired > 0 && abs(rel) >= 25
            if (!ok) continue
            val score = abs(rel) - abs(c - target) * 0.3
            if (score > bestScore) { bestScore = score; best = c }
        }
        return best
    }

    /**
     * Chỗ rẽ kế tiếp trên lộ trình sau quãng [after], trong vòng [within] mét (cho ô "Sau đó").
     * Đường cong thoai thoải không tính; gần tới đích thì là "đến nơi".
     */
    fun nextManeuver(after: Double, within: Double = 400.0): String? {
        val end = after + within
        for (i in points.indices) {
            val c = cum[i]
            if (c <= after + 30) continue
            if (c > end || c > length - 15) break
            val rel = turnAt(c)
            val a = abs(rel)
            if (a < 35) continue
            val right = rel > 0
            return when {
                a >= 155 -> Maneuver.UTURN
                a >= 115 -> if (right) Maneuver.SHARP_RIGHT else Maneuver.SHARP_LEFT
                a >= 55 -> if (right) Maneuver.RIGHT else Maneuver.LEFT
                else -> if (right) Maneuver.SLIGHT_RIGHT else Maneuver.SLIGHT_LEFT
            }
        }
        return if (length - after in 30.0..within) Maneuver.ARRIVE else null
    }

    // ---------------------------------------------------------------- Lưu / đọc

    fun encode(): String = listOf(
        "v2", createdAt.toString(), vehicle, source,
        "${dest.lat},${dest.lon}",
        (destName ?: "").replace("|", " ").replace("\n", " "),
        via.joinToString(";") { "${it.lat},${it.lon}" },
        durationS.toLong().toString(),
        stepsToB64(rawStepsForSave()),
        Polyline.encode(points),
    ).joinToString("|")

    private fun rawStepsForSave(): List<NavStep> = steps

    companion object {
        fun of(r: Router.Result, dest: LatLon, destName: String?, via: List<LatLon>, vehicle: String) =
            TripRoute(r.points, dest, destName, via, vehicle, r.source, System.currentTimeMillis(), r.steps, r.durationS)

        private fun stepsToB64(steps: List<NavStep>): String {
            if (steps.isEmpty()) return ""
            val a = org.json.JSONArray()
            for (s in steps) a.put(org.json.JSONObject()
                .put("m", s.maneuver).put("s", s.street ?: "").put("i", s.instruction)
                .put("a", s.at.lat).put("o", s.at.lon).put("x", s.exitNo ?: 0).put("l", Math.round(s.along * 10) / 10.0))
            return java.util.Base64.getEncoder().encodeToString(a.toString().toByteArray())
        }

        private fun stepsFromB64(b: String): List<NavStep> {
            if (b.isBlank()) return emptyList()
            val a = org.json.JSONArray(String(java.util.Base64.getDecoder().decode(b)))
            return (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                NavStep(o.getString("m"), o.optString("s").ifBlank { null }, o.optString("i"),
                    LatLon(o.getDouble("a"), o.getDouble("o")), o.optDouble("l", 0.0), exitNo = o.optInt("x", 0).takeIf { it > 0 })
            }
        }

        fun decode(s: String): TripRoute? = try {
            fun ll(x: String) = x.split(",").let { LatLon(it[0].toDouble(), it[1].toDouble()) }
            if (s.startsWith("v2|")) {
                val f = s.split("|", limit = 10)   // nét đường có thể chứa "|", để cuối cùng
                if (f.size < 10) null else TripRoute(
                    points = Polyline.decode(f[9]),
                    dest = ll(f[4]),
                    destName = f[5].ifBlank { null },
                    via = if (f[6].isBlank()) emptyList() else f[6].split(";").map { ll(it) },
                    vehicle = f[2], source = f[3], createdAt = f[1].toLong(),
                    rawSteps = stepsFromB64(f[8]), durationS = f[7].toDoubleOrNull() ?: 0.0,
                )
            } else {
                val f = s.split("|", limit = 8)
                if (f.size < 8 || f[0] != "v1") null else TripRoute(
                    points = Polyline.decode(f[7]),
                    dest = ll(f[4]),
                    destName = f[5].ifBlank { null },
                    via = if (f[6].isBlank()) emptyList() else f[6].split(";").map { ll(it) },
                    vehicle = f[2], source = f[3], createdAt = f[1].toLong(),
                )
            }
        } catch (e: Exception) {
            null
        }
    }
}

/** Mã hóa nét đường kiểu Google (độ chính xác 5 chữ số). */
object Polyline {
    fun decode(s: String, precision: Int = 5): List<LatLon> {
        val factor = Math.pow(10.0, precision.toDouble())
        val out = ArrayList<LatLon>()
        var i = 0
        var lat = 0L
        var lon = 0L
        while (i < s.length) {
            for (k in 0..1) {
                var shift = 0
                var result = 0L
                while (true) {
                    val b = s[i++].code - 63
                    result = result or ((b and 0x1f).toLong() shl shift)
                    shift += 5
                    if (b < 0x20) break
                }
                val delta = if (result and 1L != 0L) (result shr 1).inv() else result shr 1
                if (k == 0) lat += delta else lon += delta
            }
            out += LatLon(lat / factor, lon / factor)
        }
        return out
    }

    fun encode(pts: List<LatLon>): String {
        val sb = StringBuilder()
        var pLat = 0L
        var pLon = 0L
        fun put(v: Long) {
            var x = if (v < 0) (v shl 1).inv() else v shl 1
            while (x >= 0x20) { sb.append(((0x20 or (x and 0x1f).toInt()) + 63).toChar()); x = x shr 5 }
            sb.append((x + 63).toInt().toChar())
        }
        for (p in pts) {
            val lat = Math.round(p.lat * 1e5)
            val lon = Math.round(p.lon * 1e5)
            put(lat - pLat); put(lon - pLon)
            pLat = lat; pLon = lon
        }
        return sb.toString()
    }
}
