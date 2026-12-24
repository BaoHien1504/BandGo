package com.jun.bandnav

import java.text.Normalizer
import java.util.Locale

/** Mã các loại chỉ dẫn. */
object Maneuver {
    const val LEFT = "L"
    const val RIGHT = "R"
    const val SLIGHT_LEFT = "SL"
    const val SLIGHT_RIGHT = "SR"
    const val SHARP_LEFT = "HL"
    const val SHARP_RIGHT = "HR"
    const val UTURN = "U"
    const val ROUNDABOUT = "RB"
    const val STRAIGHT = "S"
    const val ARRIVE = "A"
    const val KEEP_LEFT = "KL"
    const val KEEP_RIGHT = "KR"
    const val MERGE = "M"
    const val RAMP_LEFT = "EL"
    const val RAMP_RIGHT = "ER"
    const val FERRY = "F"
    const val UNKNOWN = "X"

    /** Góc lệch so với hướng đang đi (độ, chiều kim đồng hồ). null = không xác định. */
    fun angle(m: String): Double? = when (m) {
        LEFT -> -90.0
        RIGHT -> 90.0
        SLIGHT_LEFT -> -45.0
        SLIGHT_RIGHT -> 45.0
        SHARP_LEFT -> -135.0
        SHARP_RIGHT -> 135.0
        UTURN -> 180.0
        STRAIGHT, MERGE, FERRY -> 0.0
        KEEP_LEFT -> -20.0
        KEEP_RIGHT -> 20.0
        RAMP_LEFT -> -35.0
        RAMP_RIGHT -> 35.0
        else -> null
    }
}

data class Guidance(
    val maneuver: String,
    /** Khoảng cách tới ngã rẽ (mét), null nếu thông báo không ghi. */
    val distanceM: Int?,
    /** Khoảng cách như Google Maps hiển thị, ví dụ "300m". */
    val distanceText: String?,
    /** Tên đường sẽ rẽ vào (nếu đọc được). */
    val street: String?,
    /** Câu chỉ dẫn gốc, đã bỏ phần khoảng cách. */
    val instruction: String,
    /** Bước ngay sau đó nếu Google Maps có ghi ("Sau đó rẽ trái"), null nếu không. */
    val thenManeuver: String? = null,
    /** Câu gốc của bước sau đó. */
    val thenText: String? = null,
    /** Dòng phụ của Google Maps: thời gian / quãng đường còn lại / giờ đến (nếu có). */
    val eta: String? = null,
    /** Số thứ tự bước (chỉ khi app tự dẫn đường): hai lần rẽ giống hệt nhau liền nhau vẫn là hai bước. */
    val stepId: Int? = null,
    /** Thay cho tên đường khi so ngã rẽ (tự dẫn đường). */
    val keyName: String? = null,
    /** Tên đường (hoặc điểm đến) của bước sau đó, nếu biết. */
    val thenStreet: String? = null,
) {
    /** Các tên của đường sắp rẽ vào ("A / B" → [A, B]), bỏ phần "Lối ra N". */
    fun streetNames(): List<String> =
        street.orEmpty().replace(Regex("""^Lối ra \d+\s*[·:,-]?\s*"""), "")
            .split("/", ";").map { it.trim() }.filter { it.length >= 2 }

    /** Khóa nhận diện một ngã rẽ, để mỗi ngã rẽ chỉ gửi một lần. */
    val key: String get() = (stepId?.let { "$it|" } ?: "") + maneuver + "|" + fold(keyName ?: street ?: instruction)
}

/**
 * Đọc nội dung thông báo dẫn đường của Google Maps (tiếng Việt hoặc tiếng Anh).
 * Google Maps không có API công khai cho việc này nên đây là cách dò theo chữ;
 * nếu Google đổi cách viết thì cần chỉnh lại các từ khóa bên dưới.
 */
object GuidanceParser {

    private val distanceRe =
        Regex("""(\d+(?:[.,]\d+)?)\s?(km|m|mi|ft|yd)(?![\p{L}])""", RegexOption.IGNORE_CASE)

    // Từ khóa đứng trước tên đường, xếp theo độ tin cậy (nhóm đầu chắc chắn nhất).
    private val streetRes = listOf(
        """vào|lên|onto|into""",
        """về phía|hướng về|towards|toward""",
        """trên|theo|on|to""",
    ).map {
        Regex("""(?<![\p{L}])(?:$it)\s+(.+?)$""", setOf(RegexOption.IGNORE_CASE))
    }

    private val exitRe = Regex(
        """(?:lối ra thứ|ngả ra thứ|lối thoát thứ|nhánh thứ)\s*(\d+)|(\d+)(?:st|nd|rd|th)\s+exit""",
        RegexOption.IGNORE_CASE,
    )

    private val thenRe = Regex("""(?:^|[\s.,·])(?:sau đó|tiếp theo|then)\s+(.+)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    fun parse(title: CharSequence?, text: CharSequence?, bigText: CharSequence?, subText: CharSequence? = null): Guidance? {
        val t = title?.toString()?.trim().orEmpty()
        val x = text?.toString()?.trim().orEmpty()
        val b = bigText?.toString()?.trim().orEmpty()
        if (t.isEmpty() && x.isEmpty() && b.isEmpty()) return null

        // Khoảng cách: ưu tiên tiêu đề, rồi nội dung. Không đọc subText (đó là tổng quãng đường còn lại).
        val distMatch = distanceRe.find(t) ?: distanceRe.find(x) ?: distanceRe.find(b)
        val distanceM = distMatch?.let { toMeters(it.groupValues[1], it.groupValues[2]) }
        val distanceText = distMatch?.value?.replace(",", ".")?.let { normalizeDistance(it) }

        // Câu chỉ dẫn = tiêu đề + nội dung, bỏ phần khoảng cách.
        // (Google Maps có lúc để "300 m" ở tiêu đề, có lúc để "Chếch sang trái" ở tiêu đề.)
        val parts = listOf(t, x.ifEmpty { b })
            .map { stripDistance(it).lineSequence().firstOrNull().orEmpty().trim() }
            .filter { it.isNotBlank() }
        val instruction = parts.joinToString(" ").ifBlank { return null }

        val maneuver = detect(thenRe.replace(listOf(t, x, b).joinToString(" "), " "))
        var street = if (maneuver == Maneuver.ARRIVE) null else extractStreet(instruction)
        exitRe.find(instruction)?.let { m ->
            val n = m.groupValues[1].ifEmpty { m.groupValues[2] }
            if (n.isNotEmpty()) street = "Lối ra $n" + (street?.let { " · $it" } ?: "")
        }
        // "Sau đó rẽ trái" / "Then turn left": Google Maps ghi khi hai bước gần nhau
        var thenM: String? = null
        var thenT: String? = null
        for (src in listOf(x, b, t)) {
            val m = thenRe.find(src) ?: continue
            val clause = m.groupValues[1].lineSequence().first().trim()
            val tm = detect(clause)
            if (tm != Maneuver.UNKNOWN) { thenM = tm; thenT = clause; break }
        }
        // Bỏ phần "Sau đó…" khỏi câu chính để không làm sai tên đường
        val main = thenRe.replace(instruction, "").trim().ifBlank { instruction }
        if (main != instruction) {
            street = if (maneuver == Maneuver.ARRIVE) null else extractStreet(main) ?: street
        }
        val eta = subText?.toString()?.trim()?.replace(Regex("""\s+"""), " ")?.takeIf { it.isNotEmpty() && it.length < 60 }?.let { normalizeDistance(it) }
        return Guidance(maneuver, distanceM, distanceText, street, main, thenM, thenT, eta,
            thenStreet = if (thenM == null || thenM == Maneuver.ARRIVE) null else thenT?.let { extractStreet(it) })
    }

    fun detect(raw: String): String {
        val s = fold(raw)
        fun has(vararg k: String) = k.any { s.contains(it) }
        val left = firstIndex(s, "trai", "left")
        val right = firstIndex(s, "phai", "right")
        val dirLeft = left >= 0 && (right < 0 || left < right)
        val dirRight = right >= 0 && !dirLeft

        return when {
            has("quay dau", "u-turn", "u turn", "make a u") -> Maneuver.UTURN
            has("vong xuyen", "vong xoay", "vong quay", "bung binh", "roundabout", "traffic circle", "rotary") -> Maneuver.ROUNDABOUT
            has("den noi", "diem den", "dang den", "sap den", "arrive", "destination", "you have arrived") -> Maneuver.ARRIVE
            has("pha ", "ferry", "len pha") -> Maneuver.FERRY
            has("gat", "sharp") && dirLeft -> Maneuver.SHARP_LEFT
            has("gat", "sharp") && dirRight -> Maneuver.SHARP_RIGHT
            has("nhap vao", "nhap lan", "nhap lam", "merge") -> Maneuver.MERGE
            has("loi ra", "duong nhanh", "nhanh re", "loi re", "duong dan", "ramp", "exit", "take the") && dirLeft -> Maneuver.RAMP_LEFT
            has("loi ra", "duong nhanh", "nhanh re", "loi re", "duong dan", "ramp", "exit", "take the") && dirRight -> Maneuver.RAMP_RIGHT
            has("loi ra", "duong nhanh", "ramp", "take exit") -> Maneuver.RAMP_RIGHT
            has("giu ben", "giu lan", "di ve ben", "di ben", "lan ben", "keep", "stay") && dirLeft -> Maneuver.KEEP_LEFT
            has("giu ben", "giu lan", "di ve ben", "di ben", "lan ben", "keep", "stay") && dirRight -> Maneuver.KEEP_RIGHT
            has("chech", "cheo", "nhe", "slight", "bear") && dirLeft -> Maneuver.SLIGHT_LEFT
            has("chech", "cheo", "nhe", "slight", "bear") && dirRight -> Maneuver.SLIGHT_RIGHT
            dirLeft -> Maneuver.LEFT
            dirRight -> Maneuver.RIGHT
            has("di thang", "tiep tuc", "continue", "straight", "head ", "di ve huong", "huong ve", "di tiep", "chay thang") -> Maneuver.STRAIGHT
            else -> Maneuver.UNKNOWN
        }
    }

    private fun firstIndex(s: String, vararg words: String): Int {
        var best = -1
        for (w in words) {
            val re = Regex("""(^|[^a-z])$w([^a-z]|$)""")
            val m = re.find(s) ?: continue
            val i = m.range.first
            if (best < 0 || i < best) best = i
        }
        return best
    }

    private fun extractStreet(instruction: String): String? {
        val firstLine = instruction.lineSequence().firstOrNull()?.trim().orEmpty()
        // Trong mỗi nhóm lấy lần xuất hiện cuối cùng: "theo lối ra thứ 2 vào X" -> X.
        val m = streetRes.firstNotNullOfOrNull { re -> lastMatch(re, firstLine) } ?: return null
        var s = m.trim().trimEnd('.', ',', ';')
        // "Nguyễn Huệ/QL1A" -> lấy phần đầu cho gọn
        // Giữ cả hai tên khi Google Maps ghi "Cầu Dốc Trời / Đường D3" (dùng để tìm ngã rẽ trên bản đồ)
        s = s.split("/").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" / ")
        // "Đường D5A Hướng về Đường D5A" -> "Đường D5A"
        s = s.split(Regex("""\s+(?:hướng về|về phía|towards?)\s+""", RegexOption.IGNORE_CASE)).first().trim()
        if (s.isEmpty()) return null
        return if (s.length > 40) s.take(39) + "…" else s
    }

    private fun lastMatch(re: Regex, s: String): String? {
        var start = 0
        var found: String? = null
        while (start < s.length) {
            val m = re.find(s, start) ?: break
            found = m.groupValues[1]
            start = m.range.first + 1
        }
        return found
    }

    private fun stripDistance(s: String): String =
        distanceRe.replace(s, "").replace(Regex("""^[\s·•,\-–]+|[\s·•,\-–]+$"""), "").trim()

    private fun toMeters(num: String, unit: String): Int? {
        val v = num.replace(",", ".").toDoubleOrNull() ?: return null
        return when (unit.lowercase(Locale.ROOT)) {
            "km" -> (v * 1000).toInt()
            "m" -> v.toInt()
            "mi" -> (v * 1609.34).toInt()
            "ft" -> (v * 0.3048).toInt()
            "yd" -> (v * 0.9144).toInt()
            else -> null
        }
    }

    private fun normalizeDistance(s: String): String =
        s.replace(Regex("""(\d)\s?(km|m|mi|ft|yd)(?![\p{L}])""", RegexOption.IGNORE_CASE), "$1$2")
}

/** Viết thường, bỏ dấu tiếng Việt, để so khớp từ khóa. */
fun fold(s: String): String {
    val n = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
    return n.replace(Regex("\\p{Mn}+"), "").replace('đ', 'd').trim()
}
