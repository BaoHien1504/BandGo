package com.jun.bandnav

/**
 * So tên tỉnh / thành phố. Android có thể còn trả tên trước sáp nhập (1/7/2025), còn Goong và Vietmap trả tên mới,
 * nên quy hết về tên mới trước khi so.
 */
object Province {
    /** Tên mới → các tên cũ đã nhập vào. */
    private val MERGED = mapOf(
        "Tuyên Quang" to listOf("Hà Giang"), "Lào Cai" to listOf("Yên Bái"), "Thái Nguyên" to listOf("Bắc Kạn"),
        "Phú Thọ" to listOf("Vĩnh Phúc", "Hòa Bình", "Hoà Bình"), "Bắc Ninh" to listOf("Bắc Giang"), "Hưng Yên" to listOf("Thái Bình"),
        "Thành phố Hải Phòng" to listOf("Hải Dương"), "Ninh Bình" to listOf("Hà Nam", "Nam Định"), "Quảng Trị" to listOf("Quảng Bình"),
        "Thành phố Huế" to listOf("Thừa Thiên Huế"), "Thành phố Đà Nẵng" to listOf("Quảng Nam"), "Quảng Ngãi" to listOf("Kon Tum"),
        "Gia Lai" to listOf("Bình Định"), "Khánh Hòa" to listOf("Ninh Thuận"), "Lâm Đồng" to listOf("Đắk Nông", "Bình Thuận"),
        "Đắk Lắk" to listOf("Phú Yên"), "Thành phố Hồ Chí Minh" to listOf("Bình Dương", "Bà Rịa Vũng Tàu", "Ho Chi Minh City"),
        "Đồng Nai" to listOf("Bình Phước"), "Tây Ninh" to listOf("Long An"), "Thành phố Cần Thơ" to listOf("Sóc Trăng", "Hậu Giang"),
        "Vĩnh Long" to listOf("Bến Tre", "Trà Vinh"), "Đồng Tháp" to listOf("Tiền Giang"), "Cà Mau" to listOf("Bạc Liêu"), "An Giang" to listOf("Kiên Giang"),
    )

    /** Bỏ dấu và "Thành phố", "Tỉnh", "TP." */
    private fun plain(s: String): String =
        fold(s).replace(Regex("[-–—]"), " ").replace(Regex("""^(thanh pho|tinh|tp\.?)\s*"""), "").replace(Regex("""\s+"""), " ").trim()

    private val NEW_OF: Map<String, String> = MERGED.flatMap { (n, olds) -> olds.map { plain(it) to n } }.toMap()

    /** Tên theo địa giới mới ("Bình Dương" → "Thành phố Hồ Chí Minh"). */
    fun current(name: String): String = NEW_OF[plain(name)] ?: name

    /** Khóa để so hai tên tỉnh. */
    fun key(name: String): String = plain(current(name))

    /** Địa chỉ có ghi tỉnh này không (tên mới hoặc một trong các tên cũ). */
    fun inAddress(address: String, province: String): Boolean {
        val want = key(province)
        if (want.isBlank()) return true
        val a = fold(address).replace(Regex("[-–—]"), " ").replace(Regex("""\s+"""), " ")
        return a.contains(want) || NEW_OF.any { (old, n) -> plain(n) == want && a.contains(old) }
    }
}
