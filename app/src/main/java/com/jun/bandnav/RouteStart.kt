package com.jun.bandnav

/**
 * Nối chỗ đang đứng vào đầu lộ trình. Chỉ dùng cho OSRM, các dịch vụ khác giữ nguyên lộ trình nhận được.
 *
 * Dịch vụ tìm đường chỉ vẽ từ con đường gần nhất mà xe đi được. OSRM tính cho ô tô nên khi đứng trong hẻm nhỏ,
 * bãi xe hay khuôn viên, nét đường có thể bắt đầu cách chỗ đứng cả trăm mét. Không nối thì bộ dẫn đường
 * coi là lệch lộ trình ngay từ đầu, xin lại đúng lộ trình đó mãi và không gửi gì lên band.
 */
object RouteStart {
    /** Gần hơn mức này thì vẫn nằm trong sai số cho phép khi dẫn đường (50 m), để nguyên. */
    const val MIN_GAP_M = 35.0

    fun join(from: LatLon, r: Router.Result): Router.Result {
        if (r.source != "OSRM") return r
        val first = r.points.firstOrNull() ?: return r
        val gap = Geo.distance(from, first)
        if (gap < MIN_GAP_M) return r
        // Có dịch vụ đã ghi sẵn bước xuất phát ở đầu đường: dùng luôn, chỉ dời đi đúng quãng vừa nối
        val steps = r.steps.map { if (it.along > 0) it.copy(along = it.along + gap) else it }
        val hasStart = steps.firstOrNull()?.let { it.maneuver != Maneuver.ARRIVE && Geo.distance(it.at, first) < 15 } ?: true
        val out = if (hasStart) steps else listOf(NavStep(Maneuver.STRAIGHT, r.startStreet, "", first)) + steps
        return Router.Result(listOf(from) + r.points, r.source, r.lengthM + gap, out, r.durationS, r.summary, r.note, r.startStreet)
    }
}
