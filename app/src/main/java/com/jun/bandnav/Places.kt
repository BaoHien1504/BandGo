package com.jun.bandnav

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Tìm điểm đến: dịch vụ đang chọn (Vietmap hoặc Goong) → Android Geocoder → Nominatim.
 * Không tự chuyển sang dịch vụ có tính tiền mà người dùng không chọn. Chạy trên luồng nền.
 */
object Places {
    /**
     * @param osm cho hỏi cả Nominatim. Nominatim cấm tìm tự động trong lúc gõ, nên chỉ bật khi người dùng bấm nút tìm.
     * @param province chỉ giữ kết quả thuộc tỉnh / thành phố này (null = không giới hạn).
     */
    fun search(ctx: Context, query: String, near: LatLon?, keys: RouteKeys, province: String?, osm: Boolean, log: (String) -> Unit): List<Place> =
        search(ctx, query, near, keys, province, null, osm, log)

    /** Tìm địa điểm cùng tên quanh một điểm; kết quả kèm khoảng cách tới điểm đó. */
    fun searchNear(ctx: Context, query: String, origin: LatLon, keys: RouteKeys, log: (String) -> Unit): List<Place> =
        search(ctx, query, origin, keys, null, origin, true, log)

    private fun search(ctx: Context, query: String, near: LatLon?, keys: RouteKeys, province: String?, origin: LatLon?, osm: Boolean, log: (String) -> Unit): List<Place> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        var answered = false   // có dịch vụ nào trả lời được không
        fun keep(list: List<Place>) = if (province == null) list else list.filter { inProvince(it, province) }
        keys.current?.let { p ->
            try {
                val r = keep(if (p == MotoProvider.VIETMAP) VietmapPlaces.suggest(q, near, keys.vietmap) else goongAuto(q, near, keys.goong, log, origin))
                if (r.isNotEmpty()) return r
                answered = true
            } catch (e: Exception) {
                log("${p.label} tìm địa điểm lỗi: ${e.message.orEmpty().replace(keys.key(p), "•••")}")
            }
        }
        try {
            val r = keep(geocoder(ctx, q, near))
            if (r.isNotEmpty()) return r
            if (android.location.Geocoder.isPresent()) answered = true
        } catch (e: Exception) {
            log("Tìm địa điểm (Native) lỗi: ${e.message}")
        }
        if (!osm) {
            if (!answered) throw java.io.IOException("Không kết nối được dịch vụ tìm địa điểm")
            return emptyList()
        }
        return try { keep(nominatim(q, near)) } catch (e: Exception) {
            log("Tìm địa điểm (OpenStreetMap) lỗi: ${e.message}")
            if (!answered) throw java.io.IOException("Không kết nối được dịch vụ tìm địa điểm")
            emptyList()
        }
    }

    // ---------------------------------------------------------------- Tỉnh / thành phố hiện tại

    @Volatile private var provPos: LatLon? = null
    @Volatile private var provName: String? = null

    fun inProvince(p: Place, province: String): Boolean {
        val want = Province.key(province)
        if (want.isBlank()) return true
        p.province?.takeIf { it.isNotBlank() }?.let { return Province.key(it) == want }
        // Không có trường tỉnh: xem địa chỉ
        return Province.inAddress(p.address, province)
    }

    /**
     * Tỉnh / thành phố nơi mình đang đứng, theo địa giới mới: Android (miễn phí) → dịch vụ đang chọn để chỉ đường xe máy.
     * Nhớ kết quả, chỉ tra lại khi đi xa hơn 15 km. Chạy trên luồng nền.
     */
    fun currentProvince(ctx: Context, near: LatLon, keys: RouteKeys, log: (String) -> Unit): String? {
        provPos?.let { if (Geo.distance(it, near) < 15_000 && provName != null) return provName }
        var name: String? = null
        var by = "Native"
        try {
            @Suppress("DEPRECATION")
            if (android.location.Geocoder.isPresent()) name = android.location.Geocoder(ctx, java.util.Locale("vi", "VN"))
                .getFromLocation(near.lat, near.lon, 1)?.firstOrNull()?.adminArea?.ifBlank { null }
        } catch (e: Exception) { log("Không tra được tỉnh/thành phố (Native): ${e.message}") }
        val p = keys.current
        if (name == null && p != null) {
            by = p.label
            try {
                name = when (p) {
                    MotoProvider.VIETMAP -> VietmapPlaces.provinceAt(near, keys.vietmap)
                    MotoProvider.GOONG -> GoongApi.get("/v2/geocode", "/Geocode",
                        mapOf("latlng" to "%.6f,%.6f".format(java.util.Locale.ROOT, near.lat, near.lon)), keys.goong, log,
                    ) { (it.optJSONArray("results")?.length() ?: 0) > 0 }
                        .optJSONArray("results")?.optJSONObject(0)?.optJSONObject("compound")?.optString("province")?.ifBlank { null }
                }
            } catch (e: Exception) { log("Không tra được tỉnh/thành phố ($by): ${e.message.orEmpty().replace(keys.key(p), "•••")}") }
        }
        val now = name?.let { Province.current(it) } ?: return null
        provPos = near; provName = now
        log("Thành phố hiện tại: $now (theo $by${if (now != name) ", tên cũ $name" else ""})")
        return now
    }

    /** Tọa độ đã tra trong phiên này: đổi xe hay tính lại đường thì không phải trả tiền lần nữa. */
    private val resolved = java.util.concurrent.ConcurrentHashMap<String, LatLon>()

    /** Lấy tọa độ cho kết quả chỉ có placeId, bằng đúng dịch vụ đã trả kết quả đó. */
    fun resolve(p: Place, keys: RouteKeys): Place {
        if (p.pos != null) return p
        val id = p.placeId ?: throw IllegalStateException("không có tọa độ")
        val pos = resolved[id] ?: (if (p.provider == MotoProvider.VIETMAP) VietmapPlaces.position(id, keys.vietmap) else goongDetail(id, keys.goong)).also { resolved[id] = it }
        return p.copy(pos = pos)
    }

    private fun goongDetail(id: String, key: String): LatLon {
        val j = GoongApi.get("/v2/place/detail", "/Place/Detail", mapOf("place_id" to id), key) {
            it.optJSONObject("result")?.optJSONObject("geometry")?.optJSONObject("location") != null
        }
        val r = j.optJSONObject("result") ?: throw IllegalStateException(j.optString("error_message").ifBlank { j.optString("status").ifBlank { "không có chi tiết" } })
        val loc = r.optJSONObject("geometry")?.optJSONObject("location") ?: throw IllegalStateException("không có tọa độ")
        return LatLon(loc.getDouble("lat"), loc.getDouble("lng"))
    }

    private fun goongAuto(q: String, near: LatLon?, key: String, log: (String) -> Unit, origin: LatLon? = null): List<Place> {
        val params = LinkedHashMap<String, String>()
        params["input"] = q
        params["limit"] = "8"
        params["more_compound"] = "true"
        near?.let {
            params["location"] = "%.6f,%.6f".format(java.util.Locale.ROOT, it.lat, it.lon)
            params["radius"] = "50"
        }
        origin?.let { params["origin"] = "%.6f,%.6f".format(java.util.Locale.ROOT, it.lat, it.lon) }
        val j = GoongApi.get("/v2/place/autocomplete", "/Place/AutoComplete", params, key, log) { it.optJSONArray("predictions") != null }
        val arr = j.optJSONArray("predictions")
            ?: throw IllegalStateException(j.optString("error_message").ifBlank { j.optString("status").ifBlank { "không có kết quả" } })
        return (0 until arr.length()).map { i ->
            val p = arr.getJSONObject(i)
            val sf = p.optJSONObject("structured_formatting")
            val main = sf?.optString("main_text").orEmpty().ifBlank { p.optString("description").substringBefore(",") }
            val sec = sf?.optString("secondary_text").orEmpty().ifBlank { p.optString("description") }
            val prov = p.optJSONObject("compound")?.optString("province")?.ifBlank { null }
            val dist = if (p.has("distance_meters")) p.optDouble("distance_meters").takeIf { !it.isNaN() }?.toInt() else null
            Place(main, sec, null, p.optString("place_id").ifBlank { null }, prov, dist, MotoProvider.GOONG)
        }.filter { it.placeId != null }
    }

    @Suppress("DEPRECATION")
    private fun geocoder(ctx: Context, q: String, near: LatLon?): List<Place> {
        if (!android.location.Geocoder.isPresent()) return emptyList()
        val g = android.location.Geocoder(ctx, java.util.Locale("vi", "VN"))
        val list = if (near != null) g.getFromLocationName(q, 6, near.lat - 0.6, near.lon - 0.6, near.lat + 0.6, near.lon + 0.6)
            ?.takeIf { it.isNotEmpty() } ?: g.getFromLocationName(q, 6)
        else g.getFromLocationName(q, 6)
        return list.orEmpty().map { a ->
            val line = (0..a.maxAddressLineIndex).joinToString(", ") { a.getAddressLine(it) }
            Place(a.featureName?.takeIf { it.length > 2 && !it.all(Char::isDigit) } ?: line.substringBefore(","), line, LatLon(a.latitude, a.longitude), province = a.adminArea)
        }
    }

    private var lastOsm = 0L

    /** Nominatim cho tối đa 1 yêu cầu mỗi giây. */
    @Synchronized private fun nominatim(q: String, near: LatLon?): List<Place> {
        val wait = lastOsm + 1100 - android.os.SystemClock.elapsedRealtime()
        if (lastOsm > 0 && wait > 0) Thread.sleep(wait)
        lastOsm = android.os.SystemClock.elapsedRealtime()
        val vb = near?.let { "&viewbox=${it.lon - 0.5},${it.lat + 0.5},${it.lon + 0.5},${it.lat - 0.5}" }.orEmpty()
        val a = JSONArray(get("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=6&countrycodes=vn&accept-language=vi&addressdetails=1&q=${enc(q)}$vb"))
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val disp = o.optString("display_name")
            val ad = o.optJSONObject("address")
            val prov = ad?.optString("state")?.ifBlank { null } ?: ad?.optString("city")?.ifBlank { null }
            Place(o.optString("name").ifBlank { disp.substringBefore(",") }, disp, LatLon(o.getString("lat").toDouble(), o.getString("lon").toDouble()), province = prov)
        }
    }

    // ---------------------------------------------------------------- Gần đây

    fun recent(prefs: Prefs): List<Place> = try {
        val a = JSONArray(prefs.recentPlaces)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Place(o.getString("n"), o.optString("a"), LatLon(o.getDouble("lat"), o.getDouble("lon")))
        }
    } catch (e: Exception) { emptyList() }

    fun remember(prefs: Prefs, p: Place) {
        val pos = p.pos ?: return
        val list = listOf(p) + recent(prefs).filter { it.name != p.name || Geo.distance(it.pos!!, pos) > 50 }
        val a = JSONArray()
        for (x in list.take(MAX_RECENT)) a.put(JSONObject().put("n", x.name).put("a", x.address).put("lat", x.pos!!.lat).put("lon", x.pos.lon))
        prefs.recentPlaces = a.toString()
    }

    /** Số nơi gần đây giữ lại (xem hết ở màn "Gần đây"). */
    private const val MAX_RECENT = 50

    /** Trả lại danh sách như lúc trước khi bỏ một nơi. */
    fun restore(prefs: Prefs, raw: String) { prefs.recentPlaces = raw }

    fun forget(prefs: Prefs, p: Place) {
        val list = recent(prefs).filter { it != p }
        val a = JSONArray()
        for (x in list) a.put(JSONObject().put("n", x.name).put("a", x.address).put("lat", x.pos!!.lat).put("lon", x.pos.lon))
        prefs.recentPlaces = a.toString()
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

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
                j.optJSONObject("error")?.optString("message")?.ifBlank { null } ?: j.optString("message").ifBlank { null }
                    ?: j.optString("error_message").ifBlank { null }
            } catch (e: Exception) { null }
            throw IllegalStateException("HTTP $code" + (msg?.let { ": $it" } ?: ""))
        }
        return body
    }
}
