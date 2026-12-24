package com.jun.bandnav

/**
 * Che nơi đi, nơi đến trong nhật ký trước khi gửi hay chép ra ngoài: tên địa điểm, tên đường, tọa độ.
 * Giữ nguyên giờ, số mét, kiểu rẽ và các dòng kết nối band để vẫn dò lỗi được. Không dùng API Android nên thử được trên máy tính.
 */
object LogPrivacy {
    const val HIDDEN = "•••"

    /** Phần giữa hai nhóm là chỗ cần che. */
    private val RULES = listOf(
        """^(▶ Chuyến tới ).+()$""",
        """^((?:Tự dẫn đường tới |Tự dẫn đường: đổi sang |Tự dẫn đường: |Chọn tuyến để mô phỏng: |Đã tính lại lộ trình: )).+?( · [\d.,]+km · .*)$""",
        """^((?:Đã nhận lộ trình|Lộ trình|Đã lưu)[^:]*: ).+?( · [\d.,]+km · .*)$""",
        """^(Chạy thử: bắt đầu theo lộ trình ).+?( \([\d.,]+km\).*)$""",
        """^(.*dùng tiếp lộ trình ).+()$""",
        """^(Tra địa chỉ \([^)]*\)[^:]*: ).+()$""",
        """^(Nhận từ Google Maps: ).+?( \((?:có|không có) tọa độ.*)$""",
        """^(Thành phố hiện tại: ).+()$""",
        """^(Đường có camera phạt nguội trên tuyến: ).+?( \([\d.,]+ ?k?m\))$""",
        """^((?:Vào đường có|Sắp tới) camera phạt nguội: ).+()$""",
        """^(Chỗ rẽ vào ).+( nằm trên lộ trình.*)$""",
        """^(Không khớp được tên đường ').*('.*)$""",
        """^(Lộ trình không đi vào ).+()$""",
        """^(Tên đường: .*?lấy được từ bản đồ: ).+()$""",
        """^((?:Đã hiện lên band: |Chạy thử \(không gửi lên band\): )(?:\p{Lu}[\p{Lu}\p{M}]*(?: |$))*(?:~?[\d.,]+ ?k?m|khi ra hầm)?).*?((?: · (?:bản đồ|HUD|Không|Còn|OpenFreeMap).*)?)$""",
    ).map { Regex(it) }
    private val STEP = Regex("""^((?:Dẫn đường|Maps): )(?:([^·]*) · )?(.*)$""")
    private val COORD = Regex("""-?\d{1,3}\.\d{3,}\s*,\s*-?\d{1,3}\.\d{3,}""")
    private val MAC = Regex("""\b(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}\b""")
    private val LINK = Regex("""https?://\S+""")

    /** Tên nơi đến có trong các dòng này: chỗ nào nhắc lại cũng che. */
    private fun names(msgs: List<String>): List<String> =
        msgs.mapNotNull { m -> if (m.startsWith(LogBook.TRIP_MARK)) m.removePrefix(LogBook.TRIP_MARK).trim() else null }
            .flatMap { listOf(it, it.substringBefore(",").trim()) }
            .filter { it.length >= 4 && it != "điểm đến" }.distinct().sortedByDescending { it.length }

    private fun hideMsg(m: String, names: List<String>): String {
        STEP.find(m)?.let { r ->
            val (head, dist, rest) = r.destructured
            val parts = rest.split(" · sau đó: ")
            val what = parts.map { p ->
                val k = GuidanceParser.detect(p)
                if (k == Maneuver.UNKNOWN) HIDDEN else NavFace.label(k).lowercase()
            }
            return head + (if (dist.isBlank()) "" else "$dist · ") + what.joinToString(" · sau đó: ")
        }
        var s = m
        for (r in RULES) r.find(s)?.let { s = it.groupValues[1] + (if (it.groupValues[1].endsWith(" ") || it.groupValues[1].endsWith("'") ) "" else " ") + HIDDEN + it.groupValues[2]; return clean(s, names) }
        return clean(s, names)
    }

    private fun clean(s0: String, names: List<String>): String {
        var s = COORD.replace(s0, HIDDEN)
        s = LINK.replace(s, HIDDEN)
        s = MAC.replace(s, HIDDEN)
        for (n in names) if (s.contains(n)) s = s.replace(n, HIDDEN)
        return s
    }

    fun hide(lines: List<String>): List<String> {
        val msgs = lines.map { LogBook.parseLine(it)?.msg }
        val names = names(msgs.filterNotNull())
        return lines.mapIndexed { i, l ->
            val m = msgs[i] ?: return@mapIndexed clean(l, names)
            l.removeSuffix(m) + hideMsg(m, names)
        }
    }
}
