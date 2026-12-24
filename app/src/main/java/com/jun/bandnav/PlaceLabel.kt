package com.jun.bandnav

/** Tên ngắn 2 dòng cho Trang chính: "Vincom Thảo Điền" / "Song Hành Võ Nguyên Giáp, An Khánh". */
object PlaceLabel {
    /** Tách "Tên quán Đường ABC" thành tên và đường. Số nhà ("19 Đường Cao Thắng") hay "Ngã tư Đường …" thì để nguyên. */
    fun split(name: String): Pair<String, String?> {
        val n = name.trim()
        val i = n.indexOf(" Đường ")
        if (i < 3) return n to null
        val head = n.substring(0, i).trim().trimEnd(',')
        val street = n.substring(i + 7).trim()
        val first = fold(head).substringBefore(' ')
        if (street.isEmpty() || first.any { it.isDigit() } || first in setOf("nga", "dau", "cuoi", "goc", "cau", "hem")) return n to null
        // "Đường Số 250": bỏ chữ "Đường" thì khó hiểu
        return head to if (fold(street).startsWith("so ") || street.first().isDigit()) "Đường $street" else street
    }

    fun title(name: String) = split(name).first

    /** @param near nơi này ở gần chỗ đang đứng: khỏi ghi tỉnh / thành phố. */
    fun sub(p: Place, near: Boolean): String {
        val (title, street) = split(p.name)
        var parts = p.address.split(",").map { it.trim() }.filter { it.isNotEmpty() && fold(it) !in setOf("viet nam", "vietnam") }
        parts = parts.filter { fold(it) != fold(p.name) && fold(it) != fold(title) && (street == null || !fold(it).endsWith(fold(street))) }
        if (near && parts.isNotEmpty() && (parts.size > 1 || street != null)) parts = parts.dropLast(1)
        // "Phường An Khánh" → "An Khánh", còn "Phường 12" giữ nguyên
        val short = parts.map { it.replace(Regex("^(Phường|Xã|Thị trấn) (?=\\p{L})"), "") }
        return (listOfNotNull(street) + short).distinct().joinToString(", ")
    }
}
