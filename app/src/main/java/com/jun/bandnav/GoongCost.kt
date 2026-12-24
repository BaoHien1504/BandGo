package com.jun.bandnav

/** Đơn giá Goong (đ / request), bậc dưới 100.000 lượt mỗi tháng, theo goong.io/bang-gia ngày 21/12/2026. Không chịu VAT. */
enum class GoongCall(val label: String, val price: Double) {
    DIRECTION("tìm đường", 65.75),
    AUTOCOMPLETE("gợi ý địa điểm", 36.82),
    DETAIL("chi tiết địa điểm", 184.1),
    GEOCODE("đổi địa chỉ ra tọa độ", 92.05),
    REVERSE("xác định thành phố", 39.45);

    companion object {
        fun of(path: String, params: Map<String, String>): GoongCall? = when {
            path.endsWith("/direction") -> DIRECTION
            path.endsWith("/autocomplete") -> AUTOCOMPLETE
            path.endsWith("/detail") -> DETAIL
            path.endsWith("/geocode") -> if ("latlng" in params) REVERSE else GEOCODE
            else -> null
        }
    }
}

object GoongCost {
    const val TRIP = "Goong chuyến này: "
    const val IDLE = "Goong ngoài chuyến đi: "

    /** "6 request, khoảng 440đ (tìm đường 5, gợi ý địa điểm 3)"; null nếu chưa gọi lần nào. */
    fun text(n: IntArray): String? {
        val total = n.sum()
        if (total == 0) return null
        val cost = GoongCall.entries.sumOf { it.price * n[it.ordinal] }
        val dong = (Math.round(cost / 10) * 10).toString().reversed().chunked(3).joinToString(".").reversed()
        val parts = GoongCall.entries.filter { n[it.ordinal] > 0 }.joinToString(", ") { "${it.label} ${n[it.ordinal]}" }
        return "$total request, khoảng ${dong}đ ($parts)"
    }
}
