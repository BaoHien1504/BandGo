package com.jun.bandnav

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/** Tìm địa điểm bằng Vietmap (Autocomplete, Search, Place, Reverse v4), theo địa giới mới. */
object VietmapPlaces {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun ll(p: LatLon) = "%.6f,%.6f".format(Locale.ROOT, p.lat, p.lon)

    /** Gợi ý khi gõ. Kết quả chưa có tọa độ, chọn rồi mới gọi [position]. */
    fun suggest(q: String, near: LatLon?, key: String): List<Place> = list("autocomplete/v4", q, near, key)

    /** Tra cả câu địa chỉ ra tọa độ (lấy kết quả khớp nhất); null nếu không thấy. */
    fun find(address: String, near: LatLon?, key: String): LatLon? =
        list("search/v4", address, near, key).firstOrNull()?.placeId?.let { position(it, key) }

    private fun list(path: String, q: String, near: LatLon?, key: String): List<Place> {
        val a = JSONArray(Router.vietmapGet(path, "text=${enc(q)}&display_type=1" + (near?.let { "&focus=${ll(it)}" } ?: ""), key))
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
            fun str(n: String) = if (o.isNull(n)) "" else o.optString(n).trim()
            val id = str("ref_id").ifBlank { return@mapNotNull null }
            val address = str("address").split(",").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
            Place(
                str("name").ifBlank { str("display") }.ifBlank { address }, address, null, id, province(o),
                // distance tính bằng km từ focus
                distM = if (near == null || o.isNull("distance")) null else o.optDouble("distance").takeIf { !it.isNaN() }?.let { (it * 1000).toInt() },
                provider = MotoProvider.VIETMAP,
            )
        }
    }

    fun position(refId: String, key: String): LatLon {
        val o = JSONObject(Router.vietmapGet("place/v4", "refid=${enc(refId)}", key))
        val lat = o.optDouble("lat"); val lng = o.optDouble("lng")
        if (lat.isNaN() || lng.isNaN() || (lat == 0.0 && lng == 0.0)) throw IllegalStateException("Vietmap không trả tọa độ")
        return LatLon(lat, lng)
    }

    /** Tỉnh / thành phố tại một điểm; null nếu không rõ. */
    fun provinceAt(at: LatLon, key: String): String? =
        JSONArray(Router.vietmapGet("reverse/v4", "lat=%.6f&lng=%.6f&display_type=1".format(Locale.ROOT, at.lat, at.lon), key)).optJSONObject(0)?.let { province(it) }

    /** boundaries.type: 2 phường, 1 quận (chỉ có ở địa giới cũ), 0 tỉnh / thành phố. */
    private fun province(o: JSONObject): String? {
        val b = o.optJSONArray("boundaries") ?: return null
        return (0 until b.length()).mapNotNull { b.optJSONObject(it) }.firstOrNull { it.optInt("type", -1) == 0 }
            ?.let { it.optString("full_name").ifBlank { it.optString("name") } }?.ifBlank { null }
    }
}
