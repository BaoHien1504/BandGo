package com.jun.bandnav

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/** Đọc liên kết "Chia sẻ chỉ đường" của Google Maps. */
object ShareLink {
    class Waypoint(val name: String?, val pos: LatLon?)

    /** Kết quả đọc liên kết: các điểm theo thứ tự (điểm đầu là điểm đi), phương tiện Google (!3eN). */
    class Target(val points: List<Waypoint>, val mode: Int?) {
        val dest: Waypoint? get() = points.lastOrNull()
        /** Điểm dừng giữa đường có tọa độ. */
        val via: List<LatLon> get() = if (points.size <= 2) emptyList() else points.subList(1, points.size - 1).mapNotNull { it.pos }
        val origin: LatLon? get() = if (points.size >= 2) points.first().pos else null
        /** Goong: "bike" = xe máy. Google: 0 ô tô, 9 xe máy, 1 xe đạp, 2 đi bộ. */
        val vehicle: String get() = if (mode == 0) "car" else "bike"
        val modeName: String get() = when (mode) {
            0 -> "ô tô"; 9 -> "xe máy"; 1 -> "xe đạp"; 2 -> "đi bộ"; 3 -> "phương tiện công cộng"; else -> "xe máy"
        }
    }

    fun findUrl(text: String): String? =
        Regex("""https?://\S+""").find(text)?.value?.trimEnd('.', ',', ')', '"', '\'')

    private val COORD = Regex("""^\s*(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)\s*$""")
    private val DATA_COORD = Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)""")

    private fun coord(s: String): LatLon? = COORD.find(s)?.let {
        LatLon(it.groupValues[1].toDouble(), it.groupValues[2].toDouble())
    }

    /** Đọc địa chỉ google.com/maps/... (đã mở từ liên kết rút gọn). Trả null nếu không có điểm đến. */
    fun parse(url: String): Target? {
        val u = try { URLDecoder.decode(url.replace("+", "%20"), "UTF-8") } catch (e: Exception) { url }
        val mode = Regex("""!3e(\d+)""").find(u)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("""[?&](?:travelmode|dirflg)=(\w+)""").find(u)?.groupValues?.get(1)?.let {
                when (it) { "driving", "d" -> 0; "two-wheeler", "2" -> 9; "bicycling", "b" -> 1; "walking", "w" -> 2; else -> null }
            }

        // Dạng ?api=1&destination=... hoặc ?daddr=...
        val q = Regex("""[?&](?:destination|daddr)=([^&]+)""").find(u)?.groupValues?.get(1)
        if (q != null && u.substringAfter("/maps/dir/", "").substringBefore("?").isBlank()) {
            val o = Regex("""[?&](?:origin|saddr)=([^&]+)""").find(u)?.groupValues?.get(1)
            val dest = Waypoint(q, coord(q))
            return Target(listOfNotNull(o?.let { Waypoint(it, coord(it)) } ?: Waypoint(null, null), dest), mode)
        }

        val dir = u.substringAfter("/maps/dir/", "")
        if (dir.isNotEmpty()) {
            val segs = dir.substringBefore("?").split("/")
            val data = segs.firstOrNull { it.startsWith("data=") }.orEmpty()
            val dataCoords = DATA_COORD.findAll(data).map { LatLon(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }.iterator()
            val wps = ArrayList<Waypoint>()
            for (s in segs) {
                if (s.startsWith("data=") || s.startsWith("@") || s.startsWith("am=")) break
                val c = coord(s)
                when {
                    c != null -> wps += Waypoint(null, c)
                    s.isBlank() -> wps += Waypoint(null, null)   // "Vị trí của bạn"
                    else -> wps += Waypoint(s.trim(), if (dataCoords.hasNext()) dataCoords.next() else null)
                }
            }
            while (wps.size > 1 && wps.last().name == null && wps.last().pos == null) wps.removeAt(wps.size - 1)
            if (wps.size < 2 || wps.last().pos == null && wps.last().name == null) return null
            return Target(wps, mode)
        }

        // Dạng /maps/place/Tên/@lat,lon,...: chỉ có điểm đến
        val place = u.substringAfter("/maps/place/", "")
        if (place.isNotEmpty()) {
            val name = place.substringBefore("/").trim()
            val pos = DATA_COORD.findAll(u).lastOrNull()?.let { LatLon(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }
                ?: Regex("""@(-?\d+\.\d+),(-?\d+\.\d+)""").find(u)?.let { LatLon(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }
            return Target(listOf(Waypoint(null, null), Waypoint(name, pos)), mode)
        }
        // Dạng ?q=Tên,+Địa chỉ (liên kết chia sẻ một địa điểm)
        Regex("""[?&](?:q|query)=([^&]+)""").find(u)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }?.let { q ->
            return Target(listOf(Waypoint(null, null), Waypoint(q, coord(q))), mode)
        }
        return null
    }

    private val GOOGLE = Regex("""^([a-z0-9-]+\.)*(google\.[a-z]{2,3}(\.[a-z]{2})?|goo\.gl|g\.co)$""")

    /** Chỉ đi theo địa chỉ HTTPS của Google: app khác có thể chia sẻ một địa chỉ bất kỳ vào đây. */
    fun isGoogle(url: String): Boolean = try {
        val u = URL(url)
        u.protocol == "https" && u.port == -1 && u.userInfo == null && GOOGLE.matches(u.host.lowercase())
    } catch (e: Exception) { false }

    /** Mở liên kết rút gọn (maps.app.goo.gl) để lấy địa chỉ google.com/maps/... */
    fun resolve(url: String): String {
        var cur = url.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
        repeat(8) {
            if (!isGoogle(cur)) throw IllegalArgumentException("không phải liên kết Google Maps")
            if (cur.contains("/maps/dir/") || cur.contains("/maps/place/") || cur.contains("destination=") || cur.contains("daddr=")) return cur
            val c = URL(cur).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36")
            val code = c.responseCode
            val loc = c.getHeaderField("Location")
            c.disconnect()
            if (code !in 300..399 || loc == null) return cur
            var next = URL(URL(cur), loc).toString()
            // Trang đồng ý cookie: địa chỉ thật nằm trong tham số continue
            if (next.contains("consent.google")) {
                Regex("""[?&]continue=([^&]+)""").find(next)?.let { next = URLDecoder.decode(it.groupValues[1], "UTF-8") }
            }
            cur = next.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
        }
        return cur
    }
}
