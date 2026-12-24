package com.jun.bandnav

/** Một kết quả tìm địa điểm. pos = null: cần tra chi tiết bằng [placeId] mới có tọa độ. */
data class Place(
    val name: String, val address: String, val pos: LatLon?, val placeId: String? = null, val province: String? = null,
    /** Khoảng cách tới điểm đang đứng / điểm chia sẻ khi tìm, mét. */
    val distM: Int? = null,
    /** Dịch vụ đã trả kết quả này (để tra [placeId] đúng chỗ). */
    val provider: MotoProvider? = null,
)
