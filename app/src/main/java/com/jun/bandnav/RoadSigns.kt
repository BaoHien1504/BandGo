package com.jun.bandnav

import org.json.JSONObject
import java.io.File
import java.util.Locale

/** Giới hạn tốc độ. [byLaw]: đoạn này bản đồ chưa ghi biển, số tính theo Thông tư 38/2024 (chỉ để ghi nhật ký). */
data class SpeedLimit(val kmh: Int, val byLaw: Boolean)

/** Đoạn đường OpenStreetMap kèm thông tin để biết tốc độ. Số 0 = không ghi. */
class SignWay(
    val hw: String,
    /** 1 = một chiều theo chiều vẽ, -1 = ngược chiều vẽ, 0 = hai chiều. */
    val oneway: Int,
    val lanes: Int,
    val max: Int, val maxFwd: Int, val maxBwd: Int, val moto: Int,
    /** Tốc độ ghi riêng cho ô tô. */
    val car: Int,
    /** Đường / làn cấm xe máy (thường có đường song song cho xe máy ngay bên cạnh). */
    val noMoto: Boolean,
    val name: String,
    val points: List<LatLon>,
) {
    fun encode() = listOf(hw, oneway, lanes, max, maxFwd, maxBwd, moto, car, if (noMoto) 1 else 0, name.replace('|', ' '), Polyline.encode(points)).joinToString("|")

    companion object {
        fun decode(s: String): SignWay? = try {
            val f = s.split("|", limit = 11)   // nét đường có thể chứa "|", để cuối cùng
            SignWay(f[0], f[1].toInt(), f[2].toInt(), f[3].toInt(), f[4].toInt(), f[5].toInt(), f[6].toInt(), f[7].toInt(), f[8] == "1", f[9], Polyline.decode(f[10]))
        } catch (e: Exception) { null }

        private val NUM = Regex("""^\s*(\d{1,3})""")
        private fun num(s: String?) = s?.let { NUM.find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: 0

        fun of(tag: (String) -> String?, points: List<LatLon>): SignWay? {
            val hw = tag("highway") ?: return null
            if (points.size < 2) return null
            val ring = tag("junction") == "roundabout" || tag("junction") == "circular"
            val one = when (tag("oneway")) { "yes", "1", "true" -> 1; "-1", "reverse" -> -1; "no" -> 0; else -> if (ring || hw == "motorway") 1 else 0 }
            return SignWay(hw, one, num(tag("lanes")), num(tag("maxspeed")), num(tag("maxspeed:forward")), num(tag("maxspeed:backward")), num(tag("maxspeed:motorcycle")),
                num(tag("maxspeed:motorcar")), tag("motorcycle") == "no", (tag("name") ?: "").replace("\n", " "), points)
        }
    }
}

object SpeedRules {
    private val MAIN = setOf("trunk", "primary", "secondary", "tertiary")
    /** Mức cao nhất của xe máy trong khu đông dân cư. */
    private const val BIKE_MAX = 60

    /**
     * Tốc độ tối đa trên đoạn [w], null nếu không đủ thông tin.
     * Thiếu biển thì theo Thông tư 38/2024, luôn lấy mức trong khu đông dân cư (thấp hơn ngoài khu dân cư):
     * đường đôi hoặc một chiều từ 2 làn: 60; hai chiều hoặc một chiều 1 làn: 50.
     * Trong khu đông dân cư, mức này giống nhau cho xe máy và ô tô.
     */
    fun limitOf(w: SignWay, forward: Boolean, bike: Boolean): SpeedLimit? {
        if (bike && w.moto > 0) return SpeedLimit(w.moto, false)
        if (!bike && w.car > 0) return SpeedLimit(w.car, false)
        val tag = (if (forward) w.maxFwd else w.maxBwd).takeIf { it > 0 } ?: w.max
        if (tag > 0) {
            // Số chung trên 60 thường là của ô tô, xe máy không được chạy tới mức đó
            return if (bike && tag > BIKE_MAX) SpeedLimit(BIKE_MAX, true) else SpeedLimit(tag, false)
        }
        if (w.hw !in MAIN) return null
        return when {
            w.oneway == 0 -> SpeedLimit(50, true)
            w.lanes >= 2 -> SpeedLimit(60, true)
            w.lanes == 1 -> SpeedLimit(50, true)
            else -> null
        }
    }
}

/** Giao lộ có camera phạt nguội. [r]: lộ trình đi qua trong bán kính này (m) thì tính là có qua. */
/** [own]: báo riêng cả khi nằm trên đường đã có trong [CameraRoads] (đường dài, báo một lần lúc vào thì dễ quên). */
class Camera(val name: String, val lat: Double, val lon: Double, val r: Double = 35.0, val own: Boolean = false)

/**
 * Các nút trên Quốc lộ 51 và 28 giao lộ có camera AI ở TP.HCM đã được công bố (báo Tuổi Trẻ 20/11/2025). Tọa độ lấy từ OpenStreetMap.
 * Dùng cho lúc đi ngang qua giao lộ từ một đường không nằm trong [CameraRoads].
 */
object Cameras {
    val LIST = listOf(
        // Quốc lộ 51, Phú Mỹ – Bà Rịa – Vũng Tàu: 18 nút có camera, đây là các nút đã được nêu tên
        Camera("Quốc lộ 51 – KCN Mỹ Xuân A", 10.64878, 107.04145, 60.0, true),
        Camera("Quốc lộ 51 – KCN Mỹ Xuân A2", 10.63454, 107.04804, 60.0, true),
        Camera("Quốc lộ 51 – Võ Văn Kiệt (Mỹ Xuân – Ngãi Giao)", 10.62349, 107.05459, 60.0, true),
        Camera("Quốc lộ 51 – Đường vào cảng Cái Mép", 10.56391, 107.05936, 60.0, true),
        Camera("Quốc lộ 51 – Hội Bài – Châu Pha", 10.51852, 107.08541, 60.0, true),
        Camera("Võ Nguyên Giáp – Trường Sa", 10.43908, 107.16217, 60.0, true),
        // Các ngã có đèn tín hiệu khác trên đoạn này: QL51 dùng đèn tự nhận diện vi phạm, nhưng chưa có danh sách từng nút
        Camera("Quốc lộ 51 – Hoàng Diệu (đèn tín hiệu)", 10.60559, 107.05474, 60.0, true),
        Camera("Quốc lộ 51 – Nguyễn Văn Linh (đèn tín hiệu)", 10.59983, 107.05467, 60.0, true),
        Camera("Quốc lộ 51 – Trần Hưng Đạo (đèn tín hiệu)", 10.58814, 107.05515, 60.0, true),
        Camera("Quốc lộ 51 – Nguyễn Huệ (đèn tín hiệu)", 10.57764, 107.05537, 60.0, true),
        Camera("Quốc lộ 51 – Hoàng Sa (đèn tín hiệu)", 10.49988, 107.10041, 60.0, true),
        Camera("Quốc lộ 51 – Cách Mạng Tháng Tám (đèn tín hiệu)", 10.49951, 107.15736, 60.0, true),
        Camera("Điện Biên Phủ – Nguyễn Thông", 10.77786, 106.68489),
        Camera("Điện Biên Phủ – Bà Huyện Thanh Quan", 10.77897, 106.68609),
        Camera("Điện Biên Phủ – Trương Định", 10.78006, 106.68722),
        Camera("Điện Biên Phủ – Trần Quốc Thảo", 10.78125, 106.68846),
        Camera("Điện Biên Phủ – Lê Quý Đôn", 10.78240, 106.68967),
        Camera("Điện Biên Phủ – Pasteur", 10.78436, 106.69166),
        Camera("Điện Biên Phủ – Phạm Ngọc Thạch", 10.78548, 106.69281),
        Camera("Điện Biên Phủ – Hai Bà Trưng", 10.78645, 106.69374),
        Camera("Điện Biên Phủ – Đinh Tiên Hoàng", 10.79041, 106.69749),
        Camera("Nguyễn Thị Minh Khai – Pasteur", 10.78051, 106.69588),
        Camera("Nguyễn Thị Minh Khai – Hai Bà Trưng", 10.78288, 106.69812),
        Camera("Nguyễn Thị Minh Khai – Mạc Đĩnh Chi", 10.78457, 106.69968),
        Camera("Nguyễn Thị Minh Khai – Đinh Tiên Hoàng", 10.78659, 106.70161),
        Camera("Nguyễn Thị Minh Khai – Nguyễn Bỉnh Khiêm", 10.78863, 106.70352),
        Camera("Võ Thị Sáu – Hai Bà Trưng", 10.78786, 106.69197),
        Camera("Võ Thị Sáu – Pasteur", 10.78591, 106.68999),
        Camera("Võ Thị Sáu – Trương Định", 10.78128, 106.68542),
        Camera("Võ Thị Sáu – Bà Huyện Thanh Quan", 10.78010, 106.68424),
        Camera("Võ Thị Sáu – Nguyễn Thông", 10.77891, 106.68306),
        Camera("Xô Viết Nghệ Tĩnh – Nguyễn Văn Lạc", 10.79546, 106.71000),
        Camera("Xô Viết Nghệ Tĩnh – Phan Văn Hân", 10.79275, 106.70741),
        Camera("Nguyễn Hữu Cảnh – The Manor", 10.79343, 106.71822),
        Camera("Ngã tư Bình Thái", 10.83549, 106.76586, 60.0),
        Camera("Nguyễn Thị Định – Đường A", 10.76297, 106.78327),
        Camera("Đặng Thúc Vịnh – Tô Ký", 10.88767, 106.60242),
        Camera("Đặng Thúc Vịnh – Trịnh Thị Miếng", 10.89085, 106.61343),
        Camera("Đặng Thúc Vịnh – Nguyễn Thị Ngâu", 10.89531, 106.62175),
        Camera("Đặng Thúc Vịnh – Lê Văn Khương", 10.90890, 106.64430),
    )
}

/**
 * Các đường ở TP.HCM có ít nhất một camera phạt nguội hoặc camera giám sát theo các danh sách đã đăng
 * (Tuổi Trẻ 20/11/2025, bản tổng hợp cập nhật 09/11/2026). Không rõ vị trí từng chiếc nên báo suốt đường.
 */
object CameraRoads {
    /** Vùng xét (nam, tây, bắc, đông): nhiều tên đường trùng ở quận / tỉnh khác. */
    private class Area(val s: Double, val w: Double, val n: Double, val e: Double, vararg val names: String) {
        val keys = names.map { key(it) }.toSet()
        fun has(p: LatLon) = p.lat in s..n && p.lon in w..e
    }

    private val AREAS by lazy {
        listOf(
            // Quận 1, 3, 10
            Area(10.755, 106.665, 10.806, 106.730, "Điện Biên Phủ", "Nguyễn Thị Minh Khai", "Võ Thị Sáu", "Lê Duẩn", "Hai Bà Trưng", "Lý Tự Trọng",
                "Nguyễn Thái Học", "Nguyễn Thị Nghĩa", "Lê Lợi", "Tôn Đức Thắng", "Đinh Tiên Hoàng", "Nam Kỳ Khởi Nghĩa", "Pasteur", "Phạm Ngọc Thạch", "Trương Định",
                // Mới có trong danh sách tổng hợp, chưa được xác nhận: báo thừa còn hơn bỏ sót
                "Lê Thánh Tôn", "Nguyễn Huệ", "Đồng Khởi"),
            // Bình Thạnh
            Area(10.776, 106.690, 10.835, 106.730, "Xô Viết Nghệ Tĩnh", "Nguyễn Hữu Cảnh", "Đinh Tiên Hoàng", "Đinh Bộ Lĩnh"),
            // Thủ Đức (Xa lộ Hà Nội có đoạn đã đổi tên thành Võ Nguyên Giáp)
            Area(10.745, 106.715, 10.900, 106.870, "Xa lộ Hà Nội", "Võ Nguyên Giáp", "Mai Chí Thọ", "Nguyễn Thị Định", "Đồng Văn Cống", "Nguyễn Duy Trinh", "Nguyễn Xiển"),
            // Quận 5, 6, Bình Tân
            Area(10.680, 106.550, 10.830, 106.710, "Võ Văn Kiệt", "Hùng Vương", "Nguyễn Chí Thanh", "An Dương Vương", "Trần Phú", "Kinh Dương Vương", "Nguyễn Thị Tú", "Lê Trọng Tấn"),
            // Tân Bình, sân bay
            Area(10.790, 106.630, 10.830, 106.685, "Trường Sơn", "Cộng Hòa", "Hoàng Văn Thụ", "Hồng Hà", "Bạch Đằng"),
            // Hóc Môn, Quận 12 (có camera ở chỗ giao với Đặng Thúc Vịnh)
            Area(10.835, 106.580, 10.930, 106.670, "Tô Ký", "Lê Văn Khương"),
            // Quốc lộ 1 và 22 (tên cũ và tên mới), Hóc Môn
            Area(10.650, 106.480, 10.980, 106.880, "Quốc lộ 1", "Quốc lộ 1A", "Đỗ Mười", "Lê Đức Anh", "Lê Khả Phiêu", "Quốc lộ 22", "Lê Quang Đạo", "Phan Văn Khải", "Đặng Thúc Vịnh"),
            // Quốc lộ 51 từ KCN Mỹ Xuân (giáp Đồng Nai) tới vòng xoay Bà Rịa, đoạn qua Phú Mỹ có tên Độc Lập
            Area(10.486, 107.030, 10.653, 107.180, "Quốc lộ 51", "QL51", "QL.51"),
            Area(10.505, 107.030, 10.653, 107.100, "Độc Lập"),
            // Đoạn cũ của Quốc lộ 51, từ vòng xoay Bà Rịa tới nút Trường Sa (Vũng Tàu)
            Area(10.436, 107.150, 10.490, 107.180, "Quốc lộ 51", "Quốc lộ 51A", "QL51", "Đường tỉnh 994C", "ĐT.994C", "Võ Nguyên Giáp"),
        )
    }

    private val PREFIX = Regex("^(duong|pho|dai lo|song hanh) ")
    private val keyCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** Tên để so: không dấu, bỏ "Đường", "Phố", "Đại lộ", "Song hành" (đường song hành thường là chỗ xe máy chạy). */
    fun key(name: String): String = keyCache.getOrPut(name) {
        var s = fold(name)
        while (true) { val t = s.replace(PREFIX, ""); if (t == s) break; s = t }
        s
    }

    /** Tên đường nếu đường [name] tại [p] có camera, null nếu không. */
    fun at(name: String?, p: LatLon): String? {
        if (name.isNullOrBlank()) return null
        // Có dịch vụ ghi nhiều tên: "Đỗ Mười / QL1"
        for (n in name.split(" / ")) {
            val k = key(n)
            if (AREAS.any { it.has(p) && k in it.keys }) return n.trim().let { if (it.startsWith("Đường tỉnh")) it else it.removePrefix("Đường ").removePrefix("Đại lộ ") }
        }
        return null
    }

    private val LINK = Regex("^(cau|ham(?! nghi)|vong xoay|bung binh|nga|nut giao|cong truong) ")
    /** Cầu, hầm, vòng xoay nằm giữa đường: bản đồ đặt tên riêng nên tạm mất tên đường. */
    fun isLink(name: String?) = name.isNullOrBlank() || LINK.containsMatchIn(key(name))
}

/**
 * Lúc nào thì rung báo camera: khi vào vùng có camera (ra khỏi quá [gap] mét rồi vào lại mới báo tiếp),
 * và thêm một lần cho mỗi nút [SignTrip.Zone.own] dù đang ở trong vùng.
 */
class CamWatch(private val gap: Int) {
    /** Quãng cuối cùng còn ở vùng có camera, và lộ trình đó. */
    private var last: Double? = null
    private var trip = 0L
    /** Nút báo riêng gần nhất, và chỗ đã báo. */
    private var point: String? = null
    private var pointAt = 0.0
    /** Đã ra hẳn khỏi vùng có camera. */
    var out = true; private set

    /** Có vị trí mới. @return true nếu cần báo [cam]; báo xong thì gọi [done]. */
    fun due(tripId: Long, a: Double, cam: SignTrip.Zone?): Boolean {
        // Đổi lộ trình giữa đường (tính lại vì lệch): vẫn đang ở chỗ đó thì không báo lại
        if (trip != tripId) { trip = tripId; if (last != null) last = a; pointAt = a }
        if ((last ?: 0.0) - a > 700) last = null
        if (kotlin.math.abs(a - pointAt) > 700) point = null
        val l = last
        out = l == null || a - l > gap
        if (cam == null) return false
        if (!out) last = a
        return out || (cam.own && cam.name != point)
    }

    fun done(a: Double, cam: SignTrip.Zone) {
        last = a
        if (cam.own) { point = cam.name; pointAt = a }
    }

    fun reset() { last = null; point = null; out = true }
}

/** Tốc độ và camera dọc một lộ trình. */
class SignTrip(trip: TripRoute, waysAt: (LatLon) -> List<SignWay>) {
    /** Đoạn cần báo camera. [junction]: chỉ là một giao lộ phía trước, không phải cả đường. [own]: xem [Camera.own]. */
    class Zone(val from: Double, val to: Double, val name: String, val junction: Boolean, val own: Boolean = false) {
        /** Còn bao nhiêu mét tới nút, null nếu là cả đường hoặc đã tới nút. */
        fun left(along: Double): Double? = if (junction) (to - PAST - along).takeIf { it > 0 } else null
    }

    val tripId = trip.createdAt
    private val limits: Array<SpeedLimit?>
    val zones: List<Zone>

    init {
        val bike = trip.vehicle != "car"
        val n = (trip.length / STEP).toInt() + 1
        val lim = arrayOfNulls<SpeedLimit>(n)
        val names = arrayOfNulls<String>(n)
        val cam = arrayOfNulls<String>(n)
        // Tên đường theo bước rẽ, dùng khi bản đồ chưa tải xong
        val steps = trip.steps.filter { it.maneuver != Maneuver.ARRIVE }
        var st = -1
        for (i in 0 until n) {
            val m = i * STEP
            while (st + 1 < steps.size && steps[st + 1].along <= m) st++
            val p = trip.pointAt(m)
            val near = wayFor(waysAt(p), p, trip.headingAt(m), bike)
            if (near != null) lim[i] = SpeedRules.limitOf(near.first, near.second, bike)
            names[i] = if (near != null) near.first.name else steps.getOrNull(st)?.let { trip.streetOf(it) }
            cam[i] = CameraRoads.at(names[i], p)
        }
        smooth(lim)
        limits = lim
        val roads = camZones(cam, names)
        val junctions = CameraJunctions.along(names, STEP, { trip.pointAt(it * STEP) }, waysAt).filter { it.first > 20 }.map { Zone(it.first - CAM_AHEAD, it.first + PAST, it.second, true) }
        zones = (roads + junctions + Cameras.LIST.mapNotNull { c ->
            val p = trip.locate(LatLon(c.lat, c.lon))
            if (p.off > c.r || p.along <= 20 || !c.own && roads.any { p.along >= it.from - 30 && p.along <= it.to + 30 }) null
            else Zone(p.along - CAM_AHEAD, p.along + PAST, c.name, true, c.own)
        }).sortedBy { it.from }
    }

    fun limitAt(along: Double): SpeedLimit? = limits.getOrNull((along / STEP).toInt())

    /** Đoạn có camera tại quãng [along], null nếu không có. */
    fun camAt(along: Double): Zone? = zones.filter { along >= it.from && along <= it.to }.let { l -> l.firstOrNull { it.own } ?: l.firstOrNull { !it.junction } ?: l.firstOrNull() }

    /** Tổng số mét đi trên đường có camera. */
    val camLength: Double get() = zones.filter { !it.junction }.sumOf { it.to - it.from }

    /** Tỉ lệ (%) đoạn có ghi biển và đoạn tính theo luật. */
    fun coverage(): Pair<Int, Int> {
        if (limits.isEmpty()) return 0 to 0
        val sign = limits.count { it != null && !it.byLaw }
        val law = limits.count { it != null && it.byLaw }
        return sign * 100 / limits.size to law * 100 / limits.size
    }

    companion object {
        const val STEP = 15.0
        /** Giao lộ lẻ có camera: báo trước chừng này mét. */
        const val CAM_AHEAD = 300.0
        /** Qua nút chừng này mét thì thôi báo. */
        const val PAST = 10.0
        private const val MAX_OFF = 18.0
        /** Đoạn ngắn hơn chừng này (qua ngã giao) thì giữ số của đoạn trước. */
        private const val MIN_RUN = 4
        /** Cầu / hầm giữa hai đoạn có camera, dài tối đa chừng này điểm (khoảng 2,2 km, hầm Thủ Thiêm dài 1,5 km). */
        private const val MAX_LINK = 150

        /** Bỏ các đoạn vụn ở ngã giao (dính nhầm đường cắt ngang). */
        private fun <T> smooth(a: Array<T?>) {
            var i = 0
            while (i < a.size) {
                var j = i
                while (j < a.size && a[j] == a[i]) j++
                if (i > 0 && j < a.size && j - i < MIN_RUN) for (k in i until j) a[k] = a[i - 1]
                i = j
            }
        }

        private fun camZones(cam: Array<String?>, names: Array<String?>): List<Zone> {
            smooth(cam)
            var i = 0
            while (i < cam.size) {
                var j = i
                while (j < cam.size && (cam[j] == null) == (cam[i] == null)) j++
                if (cam[i] == null && i > 0 && j < cam.size && j - i <= MAX_LINK && (i until j).all { CameraRoads.isLink(names[it]) })
                    for (k in i until j) cam[k] = cam[i - 1]
                i = j
            }
            val out = ArrayList<Zone>()
            i = 0
            while (i < cam.size) {
                var j = i
                while (j < cam.size && cam[j] == cam[i]) j++
                val c = cam[i]
                if (c != null && j - i >= MIN_RUN) out += Zone(i * STEP, j * STEP, c, false)
                i = j
            }
            return out
        }

        /** Như [wayNear], nhưng xe máy thì ưu tiên đường cho xe máy; chỉ có đường cấm xe máy thì mới dùng (lộ trình hay vẽ vào giữa đường). */
        fun wayFor(ways: List<SignWay>, p: LatLon, heading: Double, bike: Boolean): Pair<SignWay, Boolean>? =
            (if (bike) wayNear(ways.filter { !it.noMoto }, p, heading) else null) ?: wayNear(ways, p, heading)

        /** Đường đang chạy tại [p] theo hướng [heading], và có đi theo chiều vẽ của nó không. */
        fun wayNear(ways: List<SignWay>, p: LatLon, heading: Double): Pair<SignWay, Boolean>? {
            var best: Pair<SignWay, Boolean>? = null
            var bestScore = Double.MAX_VALUE
            for (w in ways) for (i in 0 until w.points.size - 1) {
                val (ax, ay) = Geo.toLocal(p, w.points[i])
                val (bx, by) = Geo.toLocal(p, w.points[i + 1])
                if (minOf(ax, bx) > MAX_OFF || maxOf(ax, bx) < -MAX_OFF || minOf(ay, by) > MAX_OFF || maxOf(ay, by) < -MAX_OFF) continue
                val dx = bx - ax
                val dy = by - ay
                val len2 = dx * dx + dy * dy
                if (len2 < 0.01) continue
                val u = ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
                val off = kotlin.math.hypot(ax + dx * u, ay + dy * u)
                if (off > MAX_OFF) continue
                val diff = Geo.angleDiff(heading, Geo.toDeg(kotlin.math.atan2(dx, dy)))
                val forward = diff <= 90
                val ang = minOf(diff, 180 - diff)
                if (ang > 35) continue
                if ((w.oneway == 1 && !forward) || (w.oneway == -1 && forward)) continue
                val score = off + ang * 0.2
                if (score < bestScore) { bestScore = score; best = w to forward }
            }
            return best
        }
    }
}

/** Tải (và nhớ trong máy) dữ liệu tốc độ dọc lộ trình đang đi. */
object RoadSigns {
    /** Cho lộ trình đang tự dẫn đường; null khi chưa có. */
    @Volatile var current: SignTrip? = null; private set

    /** Ô lưới khoảng 550 m. */
    private const val CELL = 0.005
    private const val PAD = 0.0003
    private const val BATCH = 12
    /** Chuyến rất dài thì chỉ tải chừng này ô đầu. */
    private const val MAX_CELLS = 180
    private const val KEEP_MS = 30L * 86_400_000
    private const val ROADS = "motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street"

    private data class Cell(val la: Int, val lo: Int)
    private fun cellOf(p: LatLon) = Cell(Math.floor(p.lat / CELL).toInt(), Math.floor(p.lon / CELL).toInt())

    private val mem = java.util.concurrent.ConcurrentHashMap<Cell, List<SignWay>>()
    @Volatile private var job = 0L

    fun clear() { job = 0L; current = null }

    /** Chạy trên luồng nền. Có tới đâu dùng tới đó: ô gần chỗ xuất phát tải trước. */
    fun load(cacheDir: File?, trip: TripRoute, log: (String) -> Unit) {
        val id = trip.createdAt
        job = id
        // Danh sách đường có camera có sẵn trong app: theo tên đường của các bước rẽ, không phải chờ mạng
        current = SignTrip(trip, { emptyList() })
        cacheDir?.let { File(it, "signs").deleteRecursively(); File(it, "signs2").deleteRecursively() }   // bản cũ lưu thiếu tên đường, tốc độ theo loại xe
        val dir = cacheDir?.let { File(it, "signs3").apply { mkdirs() } }
        val cells = LinkedHashSet<Cell>()
        var m = 0.0
        while (m <= trip.length) { cells += cellOf(trip.pointAt(m)); m += 60.0 }
        val need = cells.take(MAX_CELLS).filter { c -> mem[c] == null && read(dir, c)?.also { mem[c] = it } == null }
        fun publish() { if (job == id) current = SignTrip(trip, { mem[cellOf(it)] ?: emptyList() }) }
        if (need.size < cells.size) publish()
        var err: String? = null
        for (part in need.chunked(BATCH)) {
            if (job != id) return
            var ok = false
            for (attempt in 1..3) {
                try {
                    val got = fetch(part)
                    for ((c, ways) in got) { mem[c] = ways; write(dir, c, ways) }
                    ok = true
                    break
                } catch (e: Exception) {
                    err = e.message
                    if (attempt < 3) try { Thread.sleep(4000L * attempt) } catch (_: InterruptedException) { return }
                }
                if (job != id) return
            }
            if (ok) publish()
        }
        if (job != id) return
        report(log)
        if (need.any { mem[it] == null }) log("Biển tốc độ: thiếu dữ liệu một số đoạn (${err ?: "?"})")
    }

    private fun report(log: (String) -> Unit) {
        val s = current ?: return
        val (sign, law) = s.coverage()
        if (sign + law > 0) log("Biển tốc độ: $sign% tuyến có biển, $law% tính theo luật")
        val roads = s.zones.filter { !it.junction }.map { it.name }.distinct()
        if (roads.isNotEmpty()) log("Đường có camera phạt nguội trên tuyến: ${roads.joinToString(", ")} (${SelfNavigator.distText(SelfNavigator.roundDist(s.camLength))})")
    }

    private fun fetch(cells: List<Cell>): Map<Cell, List<SignWay>> {
        val q = StringBuilder("[out:json][timeout:14];(")
        for (c in cells) q.append(String.format(
            Locale.ROOT, "way[highway~\"^(%s)\"](%.4f,%.4f,%.4f,%.4f);",
            ROADS, c.la * CELL - PAD, c.lo * CELL - PAD, (c.la + 1) * CELL + PAD, (c.lo + 1) * CELL + PAD,
        ))
        q.append(");out tags geom qt;")
        val ways = Overpass.ask(q.toString()) { parse(it) }
        return cells.associateWith { c -> ways.filter { touches(it, c) } }
    }

    private fun touches(w: SignWay, c: Cell): Boolean {
        val s = c.la * CELL - PAD; val n = (c.la + 1) * CELL + PAD
        val e = (c.lo + 1) * CELL + PAD; val o = c.lo * CELL - PAD
        return w.points.minOf { it.lat } <= n && w.points.maxOf { it.lat } >= s && w.points.minOf { it.lon } <= e && w.points.maxOf { it.lon } >= o
    }

    fun parse(json: String): List<SignWay> {
        val els = JSONObject(json).optJSONArray("elements") ?: return emptyList()
        val out = ArrayList<SignWay>()
        for (i in 0 until els.length()) {
            val e = els.getJSONObject(i)
            if (e.optString("type") != "way") continue
            val geom = e.optJSONArray("geometry") ?: continue
            val tags = e.optJSONObject("tags") ?: continue
            val pts = (0 until geom.length()).mapNotNull { k -> geom.optJSONObject(k)?.let { LatLon(it.getDouble("lat"), it.getDouble("lon")) } }
            SignWay.of({ k -> tags.optString(k).ifBlank { null } }, pts)?.let { out += it }
        }
        return out
    }

    private fun file(dir: File, c: Cell) = File(dir, "${c.la}_${c.lo}.txt")

    private fun read(dir: File?, c: Cell): List<SignWay>? {
        val f = file(dir ?: return null, c)
        return try {
            if (!f.exists() || System.currentTimeMillis() - f.lastModified() > KEEP_MS) null
            else f.readLines().filter { it.isNotBlank() }.mapNotNull { SignWay.decode(it) }
        } catch (e: Exception) { null }
    }

    private fun write(dir: File?, c: Cell, ways: List<SignWay>) {
        try { file(dir ?: return, c).writeText(ways.joinToString("\n") { it.encode() }) } catch (_: Exception) {}
    }
}
