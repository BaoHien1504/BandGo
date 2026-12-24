package com.jun.bandnav

/**
 * Nhớ kết quả tìm đường gần đây: chạm lại cùng một nơi thì dùng luôn, không gọi (và trả tiền) dịch vụ lần nữa.
 * Chỉ giữ trong bộ nhớ, hết [KEEP_MS] hoặc đi khỏi chỗ cũ quá [MOVE_M] thì tìm lại.
 */
object RouteCache {
    const val KEEP_MS = 15 * 60_000L
    const val MOVE_M = 80.0
    private const val MAX = 12

    class Entry(
        val from: LatLon, val dest: LatLon, val via: List<LatLon>, val vehicle: String, val keys: RouteKeys,
        val routes: List<Router.Result>, val at: Long,
    )
    private val items = ArrayList<Entry>()
    private val places = object : LinkedHashMap<String, Place>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Place>?) = size > 60
    }

    @Synchronized
    fun get(from: LatLon, dest: LatLon, via: List<LatLon>, vehicle: String, keys: RouteKeys, now: Long = System.currentTimeMillis()): Entry? {
        items.removeAll { now - it.at !in 0..KEEP_MS }
        return items.lastOrNull {
            it.vehicle == vehicle && it.keys == keys && it.via == via && Geo.distance(it.dest, dest) < 10 && Geo.distance(it.from, from) <= MOVE_M &&
                // Qua mốc giờ cấm hầm Thủ Thiêm thì đường tốt nhất có thể đã khác
                ThuThiem.bannedAt(it.at) == ThuThiem.bannedAt(now)
        }
    }

    @Synchronized
    fun put(from: LatLon, dest: LatLon, via: List<LatLon>, vehicle: String, keys: RouteKeys, routes: List<Router.Result>, now: Long = System.currentTimeMillis()) {
        if (routes.isEmpty()) return
        // Dịch vụ đang chọn bị lỗi nên phải dùng dịch vụ khác: không nhớ, lần sau thử lại dịch vụ chính
        val want = keys.current
        if (vehicle != "car" && want != null && routes.first().source != want.label) return
        items.removeAll { it.vehicle == vehicle && it.via == via && Geo.distance(it.dest, dest) < 10 }
        items += Entry(from, dest, via, vehicle, keys, routes, now)
        while (items.size > MAX) items.removeAt(0)
    }

    /** Địa điểm đã tra ra tọa độ (tra lại cũng tốn một lượt gọi). */
    fun resolve(p: Place, find: (Place) -> Place): Place {
        val id = p.placeId ?: return find(p)
        if (p.pos != null) return find(p)
        val key = "${p.provider?.id}|$id"
        synchronized(this) { places[key] }?.let { return it }
        return find(p).also { r -> if (r.pos != null) synchronized(this) { places[key] = r } }
    }
}
