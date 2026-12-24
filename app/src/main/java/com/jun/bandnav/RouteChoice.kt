package com.jun.bandnav

/** Dịch vụ chỉ đường xe máy cần API Key. */
enum class MotoProvider(val id: String, val label: String) { VIETMAP("vietmap", "Vietmap"), GOONG("goong", "Goong") }

/** Các key đang có và dịch vụ xe máy người dùng chọn (rỗng = chưa chọn). */
data class RouteKeys(val vietmap: String, val goong: String, val moto: String = "") {
    fun key(p: MotoProvider) = if (p == MotoProvider.VIETMAP) vietmap else goong

    /** Dịch vụ đang dùng (chỉ đường xe máy và tìm địa điểm), null nếu chưa có key nào. */
    val current: MotoProvider? get() = motoOrder().firstOrNull()

    /**
     * Thứ tự thử cho xe máy: dịch vụ đã chọn → dịch vụ có key còn lại (sau đó Router mới dùng Valhalla miễn phí).
     * Chưa chọn hoặc dịch vụ đã chọn không còn key: ưu tiên Vietmap.
     */
    fun motoOrder(): List<MotoProvider> {
        val have = MotoProvider.entries.filter { key(it).isNotBlank() }
        return have.sortedBy { if (it.id == moto) 0 else 1 }
    }
}
