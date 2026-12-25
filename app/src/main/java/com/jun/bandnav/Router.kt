package com.jun.bandnav

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Xin lộ trình cả chuyến.
 *  - Ô tô: OSRM (miễn phí) → Goong ô tô (nếu có khóa).
 *  - Xe máy: dịch vụ đã chọn (Vietmap / Goong) → dịch vụ có key còn lại → Valhalla motor_scooter (miễn phí, tránh cao tốc)
 *    → OSRM (chế độ ô tô, chỉ khi mọi thứ khác đều lỗi).
 */
object Router {
    class Result(
        val points: List<LatLon>,
        val source: String,
        val lengthM: Double,
        /** Các bước rẽ (điểm thực hiện; quãng đường tính lại sau khi có nét đường). */
        val steps: List<NavStep> = emptyList(),
        /** Thời gian đi dự kiến (giây). */
        val durationS: Double = 0.0,
        /** Tên ngắn của tuyến (đường chính đi qua), nếu dịch vụ có ghi. */
        val summary: String? = null,
        /** Ghi chú kỹ thuật cho nhật ký. */
        val note: String? = null,
        /** Tên con đường ở đầu lộ trình (chỉ OSRM ghi riêng). */
        val startStreet: String? = null,
    ) {
        /** Tên đường đi qua dài nhất (khi dịch vụ không ghi summary). */
        fun via(): String? = summary ?: run {
            val named = steps.filter { !it.street.isNullOrBlank() && it.maneuver != Maneuver.ARRIVE }
            if (named.isEmpty()) return@run null
            // Bước rẽ kế tiếp cách bao xa = quãng đi trên đường đó (gần đúng theo khoảng cách giữa các điểm rẽ)
            named.zipWithNext().maxByOrNull { (a, b) -> Geo.distance(a.at, b.at) }?.first?.street ?: named.first().street
        }
    }

    fun route(from: LatLon, dest: LatLon, via: List<LatLon>, vehicle: String, keys: RouteKeys, log: (String) -> Unit): Result =
        routes(from, dest, via, vehicle, keys, false, log).first()

    /**
     * Như [route] nhưng có thể trả về nhiều tuyến (tuyến chính đầu tiên).
     * Xin thêm tuyến khác không tốn thêm request (Goong vẫn tính 1 lần Direction).
     */
    fun routes(from: LatLon, dest: LatLon, via: List<LatLon>, vehicle: String, keys: RouteKeys, alternatives: Boolean, log: (String) -> Unit): List<Result> {
        val list = find(from, dest, via, vehicle, keys, alternatives, log)
        if (list.first().source != "OSRM") return list
        val gap = Geo.distance(from, list.first().points.first())
        if (gap >= RouteStart.MIN_GAP_M) log("Lộ trình ${list.first().source} bắt đầu cách chỗ bạn ${gap.toInt()}m, nối thêm đoạn ra đường")
        return list.map { RouteStart.join(from, it) }
    }

    private fun find(from: LatLon, dest: LatLon, via: List<LatLon>, vehicle: String, keys: RouteKeys, alternatives: Boolean, log: (String) -> Unit): List<Result> {
        val errors = ArrayList<String>()
        val alt = alternatives && via.isEmpty()
        fun tryOsrm(): List<Result>? {
            for (server in OSRM) {
                try { return osrm(server, from, dest, via, alt) } catch (e: Exception) { errors += "${URL(server).host}: ${e.message}" }
            }
            return null
        }
        if (vehicle == "car") {
            tryOsrm()?.let { return it }
            if (keys.goong.isNotBlank()) try { return goong(from, dest, via, vehicle, keys.goong, log, alt) } catch (e: Exception) {
                errors += "Goong: ${e.message}"; log("Goong lỗi (${e.message})")
            }
        } else {
            val order = keys.motoOrder()
            var why = when {
                order.isEmpty() -> "chưa có API Key Vietmap hay Goong"
                order.first().id == keys.moto -> "dịch vụ đã chọn"
                order.size == 1 -> "dịch vụ duy nhất có API Key"
                else -> "mặc định"
            }
            order.forEachIndexed { i, p ->
                try {
                    val r = if (p == MotoProvider.VIETMAP) vietmap(from, dest, via, keys.vietmap, alt) else goong(from, dest, via, "bike", keys.goong, log, alt)
                    log("Tìm đường xe máy: ${p.label} ($why)")
                    r.first().note?.let { log(it) }
                    return r
                } catch (e: Exception) {
                    val m = (e.message ?: e.javaClass.simpleName).replace(keys.key(p), "•••")
                    errors += "${p.label}: $m"
                    log("${p.label} lỗi ($m), chuyển sang ${order.getOrNull(i + 1)?.label ?: "Valhalla miễn phí"}")
                    why = "${p.label} lỗi"
                }
            }
            try {
                return valhalla(from, dest, via, alt).also { log("Tìm đường xe máy: Valhalla miễn phí ($why)") }
            } catch (e: Exception) {
                errors += "Valhalla: ${e.message}"; log("Valhalla lỗi (${e.message}), dùng OSRM (chế độ ô tô)")
            }
            tryOsrm()?.let { return it }
        }
        throw IllegalStateException(errors.joinToString("; "))
    }

    /** Thử khóa Goong bằng một lộ trình ngắn ở TP.HCM. @return null nếu dùng được, ngược lại là lỗi. */
    fun testGoong(key: String): String? = try {
        goong(LatLon(10.7769, 106.7009), LatLon(10.7798, 106.6990), emptyList(), "bike", key); null
    } catch (e: Exception) {
        e.message ?: "lỗi không rõ"
    }

    /** Thử key Vietmap bằng một lộ trình ngắn (1 giao dịch). @return null nếu dùng được, ngược lại là lỗi. */
    fun testVietmap(key: String): String? = try {
        vietmap(LatLon(10.7769, 106.7009), LatLon(10.7798, 106.6990), emptyList(), key, false); null
    } catch (e: Exception) {
        (e.message ?: "lỗi không rõ").replace(key, "•••")
    }

    /** Gọi một API của Vietmap, đổi mã lỗi thành câu dễ hiểu. [query] đã mã hóa, chưa gồm apikey. */
    internal fun vietmapGet(path: String, query: String, key: String): String =
        try { get("https://maps.vietmap.vn/api/$path?apikey=${URLEncoder.encode(key, "UTF-8")}&$query") } catch (e: Exception) {
            val code = (e as? HttpFail)?.code
            throw IllegalStateException(when (code) {
                401, 403 -> "API Key sai hoặc chưa được phép (HTTP $code)"
                423 -> "hết hạn mức, API này chưa bật, hoặc dùng nhầm key bản đồ nền (HTTP 423)"
                429 -> "gọi quá nhiều, thử lại sau (HTTP 429)"
                else -> (e.message ?: e.javaClass.simpleName).replace(key, "•••")
            })
        }

    /** Vietmap Route v4, xe máy. Gửi giờ đi hiện tại (UTC) để Vietmap xét đường cấm theo giờ. */
    private fun vietmap(from: LatLon, dest: LatLon, via: List<LatLon>, key: String, alt: Boolean): List<Result> {
        val now = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        val q = (listOf(from) + via + dest).joinToString("&") { "point=" + ll(it) } +
            "&vehicle=motorcycle&points_encoded=true&time=" + URLEncoder.encode(now.toString(), "UTF-8") + (if (alt) "&alternative=true" else "")
        val j = JSONObject(vietmapGet("route/v4", q, key))
        val code = j.optString("code")
        val paths = j.optJSONArray("paths")
        if ((code.isNotBlank() && code != "OK") || paths == null || paths.length() == 0) throw IllegalStateException(when (code) {
            "ZERO_RESULTS" -> "không có lộ trình"
            "OVER_DAILY_LIMIT" -> "hết hạn mức trong ngày"
            else -> listOf(code, if (j.isNull("messages")) "" else j.optString("messages")).filter { it.isNotBlank() && it != "OK" }.joinToString(": ").ifBlank { "không có lộ trình" }
        })
        return (0 until if (alt) paths.length() else 1).mapNotNull { i ->
            try { vietmapPath(paths.getJSONObject(i), from) } catch (e: Exception) { if (i == 0) throw e else null }
        }
    }

    private fun vietmapPath(p: JSONObject, from: LatLon): Result {
        val pts = Polyline.decode(p.getString("points"))
        if (pts.size < 2) throw IllegalStateException("lộ trình rỗng")
        if (Geo.distance(pts.first(), from) > 5000) throw IllegalStateException("nét đường không bắt đầu từ chỗ bạn đứng")
        val a = p.optJSONArray("instructions")
        val ins = (0 until (a?.length() ?: 0)).map { k ->
            val o = a!!.getJSONObject(k)
            fun str(n: String) = if (o.isNull(n)) "" else o.optString(n).trim()
            VietmapIns(o.optInt("sign", 0), o.optJSONArray("interval")?.optInt(0, 0) ?: 0, o.optDouble("distance", 0.0), StepMap.stripHtml(str("text")),
                str("street_name").ifBlank { null }, o.optInt("exit_number", 0).takeIf { it > 0 })
        }
        if (ins.isEmpty()) throw IllegalStateException("lộ trình không có chỉ dẫn rẽ")
        val s = VietmapSteps.convert(pts, ins)
        return Result(pts, "Vietmap", p.optDouble("distance", 0.0), s.steps, p.optDouble("time", 0.0) / 1000, note = s.note)
    }

    private val OSRM = listOf(
        "https://router.project-osrm.org/route/v1/driving/",
        "https://routing.openstreetmap.de/routed-car/route/v1/driving/",
    )

    private fun ll(p: LatLon) = "%.6f,%.6f".format(java.util.Locale.ROOT, p.lat, p.lon)

    private fun goong(from: LatLon, dest: LatLon, via: List<LatLon>, vehicle: String, key: String, log: ((String) -> Unit)? = null, alt: Boolean = false): List<Result> {
        val dests = (via + dest).joinToString(";") { ll(it) }
        val j = GoongApi.get("/v2/direction", "/Direction",
            mapOf("origin" to ll(from), "destination" to dests, "vehicle" to vehicle) + (if (alt) mapOf("alternatives" to "true") else emptyMap()), key, log,
        ) { (it.optJSONArray("routes")?.length() ?: 0) > 0 }
        val routes = j.optJSONArray("routes")
        if (routes == null || routes.length() == 0) {
            throw IllegalStateException(j.optString("error_message").ifBlank { j.optString("status").ifBlank { "không có lộ trình" } })
        }
        return (0 until if (alt) routes.length() else 1).mapNotNull { i ->
            try { goongRoute(routes.getJSONObject(i)) } catch (e: Exception) { if (i == 0) throw e else null }
        }
    }

    private fun goongRoute(r: JSONObject): Result {
        // Ghép nét từng bước (chi tiết hơn nét tổng quát), thiếu thì dùng nét tổng quát
        val pts = ArrayList<LatLon>()
        var stepsOk = true
        var len = 0.0
        var dur = 0.0
        val navSteps = ArrayList<NavStep>()
        var lastEnd: LatLon? = null
        val legs = r.optJSONArray("legs")
        if (legs != null) for (i in 0 until legs.length()) {
            val leg = legs.getJSONObject(i)
            len += leg.optJSONObject("distance")?.optDouble("value", 0.0) ?: 0.0
            dur += leg.optJSONObject("duration")?.optDouble("value", 0.0) ?: 0.0
            val steps = leg.optJSONArray("steps")
            if (steps == null || steps.length() == 0) { stepsOk = false; continue }
            for (k in 0 until steps.length()) {
                val st = steps.getJSONObject(k)
                val text = StepMap.stripHtml(st.optString("html_instructions").ifBlank { st.optString("instruction") })
                val start = st.optJSONObject("start_location")?.let { LatLon(it.optDouble("lat"), it.optDouble("lng")) }
                st.optJSONObject("end_location")?.let { lastEnd = LatLon(it.optDouble("lat"), it.optDouble("lng")) }
                val enc = st.optJSONObject("polyline")?.optString("points").orEmpty()
                val seg = if (enc.isEmpty()) emptyList() else Polyline.decode(enc)
                if (enc.isEmpty()) stepsOk = false
                val at = start ?: seg.firstOrNull()
                if (at != null) {
                    val m = StepMap.goong(st.optString("maneuver"), text)
                    navSteps += NavStep(m, StepMap.streetFromText(text), text, at,
                        exitNo = Regex("""(?:lối ra|exit)\D{0,10}(\d+)""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toIntOrNull())
                }
                pts += if (pts.isNotEmpty() && seg.isNotEmpty() && pts.last() == seg.first()) seg.drop(1) else seg
            }
        }
        val points = if (stepsOk && pts.size >= 2) pts else Polyline.decode(r.getJSONObject("overview_polyline").getString("points"))
        if (points.size < 2) throw IllegalStateException("lộ trình rỗng")
        // Goong có sẵn bước "Bạn đã đến điểm đích" thì không thêm bước đến nơi thứ hai
        if (navSteps.lastOrNull()?.maneuver == Maneuver.ARRIVE) {
            val a = navSteps.removeAt(navSteps.size - 1)
            navSteps += a.copy(at = lastEnd ?: points.last())
        } else navSteps += NavStep(Maneuver.ARRIVE, null, "Đến nơi", lastEnd ?: points.last())
        return Result(points, if (GoongApi.lastVersion == "V1") "Goong V1" else "Goong", len, navSteps, dur, r.optString("summary").ifBlank { null })
    }

    @Volatile private var lastValhalla = 0L

    /** Máy chủ công khai: cách lần gọi trước ít nhất 3 giây. */
    @Synchronized private fun valhallaTurn() {
        val wait = lastValhalla + 3000 - System.nanoTime() / 1_000_000
        if (lastValhalla != 0L && wait > 0) Thread.sleep(wait)
        lastValhalla = System.nanoTime() / 1_000_000
    }

    /** Valhalla của FOSSGIS (miễn phí, tối đa 1 yêu cầu/giây), chế độ xe máy/xe tay ga: tránh đường cao tốc. */
    private fun valhalla(from: LatLon, dest: LatLon, via: List<LatLon>, alt: Boolean = false): List<Result> {
        val locs = org.json.JSONArray()
        for (p in listOf(from) + via + dest) locs.put(JSONObject().put("lat", p.lat).put("lon", p.lon))
        val req = JSONObject()
            .put("locations", locs)
            .put("costing", "motor_scooter")
            .put("costing_options", JSONObject().put("motor_scooter", JSONObject().put("top_speed", 60)))
            .put("directions_type", "maneuvers")
            .put("language", "vi-VN")
            .put("units", "kilometers")
            .put("alternates", if (alt) 2 else 0)
        valhallaTurn()
        val j = JSONObject(get("https://valhalla1.openstreetmap.de/route?json=" + URLEncoder.encode(req.toString(), "UTF-8")))
        val main = j.optJSONObject("trip") ?: throw IllegalStateException(j.optString("error").ifBlank { "không có lộ trình" })
        val alts = j.optJSONArray("alternates")
        val trips = listOf(main) + (0 until (alts?.length() ?: 0)).mapNotNull { alts!!.optJSONObject(it)?.optJSONObject("trip") }
        return trips.mapIndexedNotNull { i, t -> try { valhallaTrip(t) } catch (e: Exception) { if (i == 0) throw e else null } }
    }

    private fun valhallaTrip(trip: JSONObject): Result {
        val legs = trip.getJSONArray("legs")
        val pts = ArrayList<LatLon>()
        val navSteps = ArrayList<NavStep>()
        for (i in 0 until legs.length()) {
            val leg = legs.getJSONObject(i)
            val seg = Polyline.decode(leg.getString("shape"), 6)
            val mans = leg.optJSONArray("maneuvers")
            if (mans != null) for (k in 0 until mans.length()) {
                val mn = mans.getJSONObject(k)
                val type = mn.optInt("type", 0)
                // Điểm dừng giữa đường (4–6 ở chặng chưa cuối) bỏ qua
                if (type in 4..6 && i < legs.length() - 1) continue
                val idx = mn.optInt("begin_shape_index", 0).coerceIn(0, maxOf(0, seg.size - 1))
                val text = mn.optString("instruction")
                val names = mn.optJSONArray("street_names")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
                val exit = mn.optInt("roundabout_exit_count", 0).takeIf { it > 0 }
                if (seg.isNotEmpty()) navSteps += NavStep(
                    StepMap.valhalla(type, text), names.joinToString(" / ").ifBlank { null } ?: StepMap.streetFromText(text),
                    text, seg[idx], exitNo = exit,
                )
            }
            pts += if (pts.isNotEmpty() && seg.isNotEmpty() && pts.last() == seg.first()) seg.drop(1) else seg
        }
        if (pts.size < 2) throw IllegalStateException("lộ trình rỗng")
        val sum = trip.optJSONObject("summary")
        val km = sum?.optDouble("length", 0.0) ?: 0.0
        if (navSteps.none { it.maneuver == Maneuver.ARRIVE }) navSteps += NavStep(Maneuver.ARRIVE, null, "Đến nơi", pts.last())
        return Result(pts, "Valhalla", km * 1000, navSteps, sum?.optDouble("time", 0.0) ?: 0.0)
    }

    private fun osrm(server: String, from: LatLon, dest: LatLon, via: List<LatLon>, alt: Boolean = false): List<Result> {
        val coords = (listOf(from) + via + dest).joinToString(";") { "%.6f,%.6f".format(java.util.Locale.ROOT, it.lon, it.lat) }
        val j = JSONObject(get("$server$coords?overview=full&geometries=polyline&steps=true&alternatives=$alt"))
        if (j.optString("code") != "Ok") throw IllegalStateException(j.optString("message").ifBlank { j.optString("code") })
        val rs = j.getJSONArray("routes")
        return (0 until if (alt) rs.length() else 1).mapNotNull { i ->
            try { osrmRoute(rs.getJSONObject(i)) } catch (e: Exception) { if (i == 0) throw e else null }
        }
    }

    private fun osrmRoute(r: JSONObject): Result {
        val points = Polyline.decode(r.getString("geometry"))
        if (points.size < 2) throw IllegalStateException("lộ trình rỗng")
        val navSteps = ArrayList<NavStep>()
        var startStreet: String? = null
        val legs = r.optJSONArray("legs")
        if (legs != null) for (i in 0 until legs.length()) {
            val steps = legs.getJSONObject(i).optJSONArray("steps") ?: continue
            for (k in 0 until steps.length()) {
                val st = steps.getJSONObject(k)
                val mn = st.optJSONObject("maneuver") ?: continue
                val type = mn.optString("type")
                if (type == "depart" && i == 0) startStreet = st.optString("name").ifBlank { null }
                if (type == "depart" || (type == "arrive" && i < legs.length() - 1)) continue
                // Lúc ra khỏi vòng xoay OSRM ghi thêm một bước nữa: bước vào vòng xoay đã báo lối ra rồi
                if (type == "exit roundabout" || type == "exit rotary") continue
                val loc = mn.optJSONArray("location") ?: continue
                val name = st.optString("name").ifBlank { null }
                val m = StepMap.osrm(type, mn.optString("modifier").ifBlank { null })
                if (m == Maneuver.STRAIGHT && type in setOf("new name", "continue")) continue
                navSteps += NavStep(m, name, "",
                    LatLon(loc.getDouble(1), loc.getDouble(0)), exitNo = mn.optInt("exit", 0).takeIf { it > 0 })
            }
        }
        if (navSteps.none { it.maneuver == Maneuver.ARRIVE }) navSteps += NavStep(Maneuver.ARRIVE, null, "Đến nơi", points.last())
        return Result(points, "OSRM", r.optDouble("distance", 0.0), navSteps, r.optDouble("duration", 0.0), startStreet = startStreet)
    }

    private class HttpFail(val code: Int, msg: String) : IllegalStateException(msg)

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 15000
        c.setRequestProperty("User-Agent", Net.AGENT)
        val code = c.responseCode
        val body = (if (code in 200..299) c.inputStream else c.errorStream)?.let { Net.text(it) }.orEmpty()
        c.disconnect()
        if (code !in 200..299) {
            val msg = try {
                val j = JSONObject(body)
                j.optJSONObject("error")?.optString("message")?.ifBlank { null }
                    ?: j.optString("message").ifBlank { null }
                    ?: j.optString("error_message").ifBlank { null }
            } catch (e: Exception) { null }
            throw HttpFail(code, "HTTP $code" + (msg?.let { ": $it" } ?: ""))
        }
        return body
    }
}
