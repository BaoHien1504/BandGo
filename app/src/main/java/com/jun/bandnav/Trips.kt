package com.jun.bandnav

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/** Lộ trình chuyến đang đi, dùng chung cho app và phần đọc thông báo. */
object TripStore {
    /** Quá lâu thì coi như chuyến cũ. */
    private const val MAX_AGE_MS = 8L * 3600_000
    /** Giữ lộ trình chừng này sau khi Google Maps dừng dẫn đường (phòng khi Maps dừng rồi chạy lại). */
    const val RESUME_WINDOW_MS = 3L * 60_000

    @Volatile private var cached: TripRoute? = null
    @Volatile private var cachedRaw: String? = null

    fun get(prefs: Prefs): TripRoute? {
        val raw = prefs.trip
        if (raw.isBlank()) return null
        if (raw != cachedRaw) { cached = TripRoute.decode(raw); cachedRaw = raw }
        val t = cached ?: return null
        val now = System.currentTimeMillis()
        if (now - t.createdAt > MAX_AGE_MS) { clear(prefs); return null }
        // Google Maps hết dẫn đường (chưa tới nơi) quá 3 phút mà không dẫn lại → bỏ lộ trình
        val ended = prefs.tripEndedAt
        if (ended > 0 && now - ended > RESUME_WINDOW_MS) { clear(prefs); prefs.log("Hết dẫn đường quá 3 phút, đã xóa lộ trình"); return null }
        return t
    }

    fun set(prefs: Prefs, t: TripRoute) {
        val raw = t.encode()
        cached = t; cachedRaw = raw
        prefs.trip = raw
        prefs.tripEndedAt = 0L
    }

    fun clear(prefs: Prefs) {
        cached = null; cachedRaw = null
        prefs.trip = ""
        prefs.tripEndedAt = 0L
    }

    /** Tải sẵn bản đồ dọc lộ trình (chạy trên luồng đang gọi). */
    fun prefetchMap(prefs: Prefs, t: TripRoute) {
        try {
            val (had, got, bad) = MapTiles.prefetchAlong(t.points)
            prefs.log("Tải sẵn bản đồ dọc lộ trình: ${had + got} ô" + (if (got > 0) " (mới tải $got)" else "") + (if (bad > 0) ", lỗi $bad" else ""))
        } catch (e: Exception) {
            prefs.log("Tải sẵn bản đồ dọc lộ trình lỗi: ${e.message}")
        }
    }

    /** Dòng mô tả ngắn cho giao diện. */
    fun describe(t: TripRoute): String {
        val km = "%.1f".format(java.util.Locale.ROOT, t.length / 1000).replace('.', ',')
        val veh = if (t.vehicle == "car") "ô tô" else "xe máy"
        return "${t.destName ?: "Điểm đến"} · ${km}km · $veh · ${t.source}"
    }

    /** Nhận văn bản chia sẻ từ Google Maps → mở liên kết → xin lộ trình → lưu. Chạy trên luồng nền. */
    fun startFromShare(ctx: Context, text: String, done: (ok: Boolean, msg: String) -> Unit) {
        val prefs = Prefs(ctx)
        Thread {
            try {
                val url = ShareLink.findUrl(text) ?: throw IllegalStateException("Không thấy liên kết Google Maps trong nội dung chia sẻ")
                val full = ShareLink.resolve(url)
                val target = ShareLink.parse(full) ?: throw IllegalStateException("Liên kết không có điểm đến (hãy dùng Chia sẻ chỉ đường)")
                val loc = TurnEngine(ctx.applicationContext).bestLocation(300_000)
                val near = loc?.let { LatLon(it.latitude, it.longitude) } ?: target.origin
                // Chia sẻ "địa điểm" chỉ có tên + địa chỉ, không có tọa độ: tra địa chỉ ra tọa độ
                val dest = target.dest?.pos ?: target.dest?.name?.let { name ->
                    Geocode.find(ctx, name, near, prefs.routeKeys) { prefs.log(it) }
                } ?: throw IllegalStateException("Liên kết không có tọa độ điểm đến và không tra được địa chỉ")
                val from = loc?.let { LatLon(it.latitude, it.longitude) } ?: target.origin
                    ?: throw IllegalStateException("Chưa lấy được vị trí hiện tại: bật Vị trí rồi chia sẻ lại")
                val r = Router.route(from, dest, target.via, target.vehicle, prefs.routeKeys) { prefs.log(it) }
                val trip = TripRoute.of(r, dest, target.dest?.name?.substringBefore(",")?.trim(), target.via, target.vehicle)
                set(prefs, trip)
                TurnNotifier.cancelRemind(ctx)
                val msg = "Đã nhận lộ trình: ${describe(trip)}"
                prefs.log(msg + (if (r.source == "OSRM" && target.vehicle == "bike") " (dự phòng: OSRM chỉ có chế độ ô tô)" else ""))
                done(true, msg)
                prefetchMap(prefs, trip)
            } catch (e: Exception) {
                val msg = "Không nhận được lộ trình: ${e.message}"
                prefs.log(msg)
                done(false, msg)
            }
        }.start()
    }
}

/** Màn hình trong suốt nhận "Chia sẻ" từ Google Maps. */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
        if (text.isNullOrBlank()) { finish(); return }
        // Mở màn Xem trước lộ trình trong app với điểm được chia sẻ
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_SHARE, text)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }
}


/** Tra địa chỉ / tên địa điểm ra tọa độ: Android Geocoder → dịch vụ đang chọn (Vietmap / Goong) → Nominatim. */
object Geocode {
    fun find(ctx: Context, query: String, near: LatLon?, keys: RouteKeys, log: (String) -> Unit): LatLon? {
        val q = query.trim()
        // 1. Dịch vụ tra địa chỉ sẵn có của Android (thường do Google cung cấp)
        try {
            if (android.location.Geocoder.isPresent()) {
                @Suppress("DEPRECATION")
                val list = android.location.Geocoder(ctx, java.util.Locale("vi", "VN")).getFromLocationName(q, 5).orEmpty()
                pick(list.map { LatLon(it.latitude, it.longitude) }, near)?.let { log("Tra địa chỉ (Native): $q"); return it }
            }
        } catch (e: Exception) { log("Native không tra được địa chỉ: ${e.message}") }
        // 2. Dịch vụ đang chọn
        if (keys.current == MotoProvider.VIETMAP) try {
            pick(listOfNotNull(VietmapPlaces.find(q, near, keys.vietmap)), near)?.let { log("Tra địa chỉ (Vietmap): $q"); return it }
        } catch (e: Exception) { log("Vietmap không tra được địa chỉ: ${e.message}") }
        if (keys.current == MotoProvider.GOONG) try {
            val j = GoongApi.get("/v2/geocode", "/Geocode", mapOf("address" to q), keys.goong, log) { it.optJSONArray("results") != null }
            val arr = j.optJSONArray("results")
            val pts = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
                arr!!.getJSONObject(i).optJSONObject("geometry")?.optJSONObject("location")?.let { LatLon(it.getDouble("lat"), it.getDouble("lng")) }
            }
            pick(pts, near)?.let { log("Tra địa chỉ (Goong): $q"); return it }
        } catch (e: Exception) { log("Goong không tra được địa chỉ: ${e.message}") }
        // 3. Nominatim (OpenStreetMap): thử cả chuỗi, rồi bỏ dần phần đầu (tên cửa hàng, số nhà)
        val parts = q.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        for (k in 0 until maxOf(1, parts.size - 1)) {
            val sub = parts.drop(k).joinToString(", ")
            try {
                val arr = org.json.JSONArray(httpGet(
                    "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=5&countrycodes=vn&accept-language=vi&q=${enc(sub)}"))
                val pts = (0 until arr.length()).map { i -> arr.getJSONObject(i).let { LatLon(it.getString("lat").toDouble(), it.getString("lon").toDouble()) } }
                pick(pts, near)?.let { log("Tra địa chỉ (OpenStreetMap)${if (k > 0) " gần đúng" else ""}: $sub"); return it }
            } catch (e: Exception) { log("OpenStreetMap không tra được: ${e.message}"); break }
            Thread.sleep(1100) // Nominatim: tối đa 1 yêu cầu/giây
        }
        return null
    }

    /** Chọn kết quả gần mình nhất (bỏ kết quả xa hơn 150 km — thường là trùng tên ở tỉnh khác). */
    private fun pick(pts: List<LatLon>, near: LatLon?): LatLon? {
        if (pts.isEmpty()) return null
        if (near == null) return pts.first()
        return pts.filter { Geo.distance(it, near) < 150_000 }.minByOrNull { Geo.distance(it, near) }
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    private fun httpGet(url: String): String {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 12000
        c.setRequestProperty("User-Agent", Net.AGENT)
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
            return Net.text(c.inputStream)
        } finally { c.disconnect() }
    }
}
