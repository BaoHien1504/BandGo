package com.jun.bandnav

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Một con đường lấy từ OpenStreetMap. */
class Road(
    val nodes: LongArray,
    val points: List<LatLon>,
    /** 0 = đường lớn, 1 = vừa, 2 = nhỏ, 3 = hẻm/đường nội bộ */
    val rank: Int,
    /** Tên đường (name:vi nếu có), null nếu OSM không ghi tên. */
    val name: String? = null,
    /** true nếu là một đoạn vòng xoay (junction=roundabout/circular); điểm xếp theo chiều xe chạy. */
    val roundabout: Boolean = false,
)

/**
 * Tải các con đường quanh một điểm từ Overpass API (dữ liệu OpenStreetMap, miễn phí).
 * Mỗi ngã rẽ chỉ gọi một lần, bán kính nhỏ, nên rất nhẹ.
 */
object Overpass {
    private val servers = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
    )

    private const val HIGHWAYS =
        "motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|service|" +
            "motorway_link|trunk_link|primary_link|secondary_link|tertiary_link|road|pedestrian"

    fun roadsAround(center: LatLon, radiusM: Int): List<Road> {
        // Truy vấn theo khung (bbox) nhanh hơn "around" trên máy chủ Overpass
        val dLat = radiusM / 111_320.0
        val dLon = radiusM / (111_320.0 * kotlin.math.cos(Math.toRadians(center.lat)).coerceAtLeast(0.1))
        val q = String.format(
            Locale.ROOT,
            "[out:json][timeout:14];way[highway~\"^(%s)$\"](%.6f,%.6f,%.6f,%.6f);out geom qt;",
            HIGHWAYS, center.lat - dLat, center.lon - dLon, center.lat + dLat, center.lon + dLon,
        )
        return ask(q) { parse(it) }
    }

    /** Máy chủ trả lời được gần nhất, lần sau hỏi nơi này trước. */
    @Volatile private var good = 0

    /**
     * Hỏi từng máy chủ, nơi này lỗi mới sang nơi khác: tuyến đường chỉ gửi tới một nơi thay vì tất cả.
     */
    fun <T> ask(q: String, read: (String) -> T): T {
        val errors = ArrayList<String>()
        val first = good
        for (k in servers.indices) {
            val i = (first + k) % servers.size
            try {
                val r = read(get(servers[i], q))
                good = i
                return r
            } catch (e: Exception) {
                if (e is InterruptedException || Thread.currentThread().isInterrupted) throw e
                errors.add(servers[i].substringAfter("//").substringBefore("/") + ": " + (e.message ?: e.javaClass.simpleName))
            }
        }
        throw IllegalStateException(errors.joinToString(" | "))
    }

    private fun get(server: String, query: String): String {
        val data = "data=" + URLEncoder.encode(query, "UTF-8")
        // Truy vấn dài thì gửi trong thân yêu cầu (địa chỉ quá dài bị máy chủ từ chối)
        val post = data.length > 1500
        val conn = URL(if (post) server else "$server?$data").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = if (post) "POST" else "GET"
            conn.connectTimeout = 6000
            conn.readTimeout = 15000
            conn.setRequestProperty("User-Agent", Net.AGENT)
            conn.setRequestProperty("Accept", "application/json")
            if (post) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                conn.outputStream.use { it.write(data.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { Net.text(it) }.orEmpty()
            if (code != 200) throw IllegalStateException("HTTP $code ${shortText(body)}")
            if (!body.trimStart().startsWith("{")) throw IllegalStateException(overpassError(body))
            // JSON có thể kèm "remark" khi truy vấn bị ngắt giữa chừng
            Regex("\"remark\"\\s*:\\s*\"([^\"]+)\"").find(body)?.let { throw IllegalStateException(it.groupValues[1].take(140)) }
            return body
        } finally {
            conn.disconnect()
        }
    }

    /** Trang lỗi của Overpass có dòng "Error: ..." sau phần ghi công OSM. */
    private fun overpassError(body: String): String {
        val text = body.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
        val err = Regex("(Error|runtime error|rate_limited)[^.]*[.]?[^.]*", RegexOption.IGNORE_CASE).find(text)?.value
        return (err ?: text.substringAfter("ODbL.").trim().ifEmpty { text }).take(140)
    }

    /** Lấy vài chữ có nghĩa từ trang lỗi HTML/XML để ghi nhật ký. */
    private fun shortText(body: String): String =
        body.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim().take(120)

    private fun parse(json: String): List<Road> {
        val els = JSONObject(json).optJSONArray("elements") ?: return emptyList()
        val roads = ArrayList<Road>()
        for (i in 0 until els.length()) {
            val e = els.getJSONObject(i)
            if (e.optString("type") != "way") continue
            val geom = e.optJSONArray("geometry") ?: continue
            val nodesArr = e.optJSONArray("nodes") ?: continue
            if (geom.length() < 2 || geom.length() != nodesArr.length()) continue
            val pts = ArrayList<LatLon>(geom.length())
            for (j in 0 until geom.length()) {
                val g = geom.optJSONObject(j) ?: continue
                pts.add(LatLon(g.getDouble("lat"), g.getDouble("lon")))
            }
            if (pts.size != nodesArr.length()) continue
            val ids = LongArray(nodesArr.length()) { nodesArr.getLong(it) }
            val tags = e.optJSONObject("tags")
            val hw = tags?.optString("highway").orEmpty()
            val name = (tags?.optString("name:vi")?.takeIf { it.isNotBlank() }
                ?: tags?.optString("name")?.takeIf { it.isNotBlank() })?.trim()
            val junction = tags?.optString("junction").orEmpty()
            roads.add(Road(ids, pts, rankOf(hw), name, junction == "roundabout" || junction == "circular"))
        }
        return roads
    }

    private fun rankOf(hw: String): Int = when {
        hw.startsWith("motorway") || hw.startsWith("trunk") || hw.startsWith("primary") -> 0
        hw.startsWith("secondary") || hw.startsWith("tertiary") -> 1
        hw == "service" || hw == "pedestrian" -> 3
        else -> 2
    }
}
