package com.jun.bandnav

/**
 * Một bước rẽ của lộ trình tự dẫn đường.
 * @param at điểm thực hiện bước (đầu bước theo kiểu Google/Goong: "Rẽ trái vào X" xảy ra ở đầu bước)
 * @param along quãng đường tính từ đầu lộ trình tới điểm đó (m); 0 = chưa biết, TripRoute tự tính theo [at]
 */
data class NavStep(
    val maneuver: String,
    val street: String?,
    val instruction: String,
    val at: LatLon,
    val along: Double = 0.0,
    val exitNo: Int? = null,
)

/** Chuyển kiểu rẽ của từng dịch vụ sang mã [Maneuver] của app. */
object StepMap {
    /** Goong (giống Google Directions): "turn-left", "roundabout-right"… */
    fun goong(maneuver: String?, instruction: String): String {
        // Bước cuối của Goong: "Bạn đã đến điểm đích (ở bên trái)" — là đến nơi, không phải rẽ
        val t = fold(instruction)
        if (t.contains("den diem dich") || t.contains("da den noi") || t.contains("destination")) return Maneuver.ARRIVE
        // V1 ghi "turn-right", V2 ghi "right" / "slight right"
        var m = maneuver.orEmpty().lowercase().trim().replace(Regex("[\\s_]+"), "-")
        if (m in setOf("left", "right", "slight-left", "slight-right", "sharp-left", "sharp-right")) m = "turn-$m"
        if (m == "uturn" || m == "u-turn") m = "uturn-left"
        return when {
            m == "turn-left" -> Maneuver.LEFT
            m == "turn-right" -> Maneuver.RIGHT
            m == "turn-slight-left" -> Maneuver.SLIGHT_LEFT
            m == "turn-slight-right" -> Maneuver.SLIGHT_RIGHT
            m == "turn-sharp-left" -> Maneuver.SHARP_LEFT
            m == "turn-sharp-right" -> Maneuver.SHARP_RIGHT
            m.startsWith("uturn") -> Maneuver.UTURN
            m.startsWith("roundabout") -> Maneuver.ROUNDABOUT
            m == "keep-left" || m == "fork-left" -> Maneuver.KEEP_LEFT
            m == "keep-right" || m == "fork-right" -> Maneuver.KEEP_RIGHT
            m == "ramp-left" -> Maneuver.RAMP_LEFT
            m == "ramp-right" -> Maneuver.RAMP_RIGHT
            m == "merge" -> Maneuver.MERGE
            m == "ferry" || m == "ferry-train" -> Maneuver.FERRY
            m == "straight" -> Maneuver.STRAIGHT
            else -> fromText(instruction)
        }
    }

    /** Valhalla: mã loại chỉ dẫn (https://valhalla.github.io/valhalla/api/turn-by-turn/api-reference/). */
    fun valhalla(type: Int, instruction: String): String = when (type) {
        4, 5, 6 -> Maneuver.ARRIVE
        8, 17, 22 -> Maneuver.STRAIGHT
        9 -> Maneuver.SLIGHT_RIGHT
        10 -> Maneuver.RIGHT
        11 -> Maneuver.SHARP_RIGHT
        12, 13 -> Maneuver.UTURN
        14 -> Maneuver.SHARP_LEFT
        15 -> Maneuver.LEFT
        16 -> Maneuver.SLIGHT_LEFT
        18, 20 -> Maneuver.RAMP_RIGHT
        19, 21 -> Maneuver.RAMP_LEFT
        23 -> Maneuver.KEEP_RIGHT
        24 -> Maneuver.KEEP_LEFT
        25, 37, 38 -> Maneuver.MERGE
        26, 27 -> Maneuver.ROUNDABOUT
        28, 29 -> Maneuver.FERRY
        else -> fromText(instruction)
    }

    /** OSRM: type + modifier. */
    fun osrm(type: String, modifier: String?): String {
        val mod = modifier.orEmpty()
        return when (type) {
            "arrive" -> Maneuver.ARRIVE
            "roundabout", "rotary", "roundabout turn", "exit roundabout", "exit rotary" -> Maneuver.ROUNDABOUT
            "merge" -> Maneuver.MERGE
            "on ramp", "off ramp" -> if (mod.contains("left")) Maneuver.RAMP_LEFT else Maneuver.RAMP_RIGHT
            "fork" -> if (mod.contains("left")) Maneuver.KEEP_LEFT else Maneuver.KEEP_RIGHT
            else -> when (mod) {
                "left" -> Maneuver.LEFT
                "right" -> Maneuver.RIGHT
                "slight left" -> Maneuver.SLIGHT_LEFT
                "slight right" -> Maneuver.SLIGHT_RIGHT
                "sharp left" -> Maneuver.SHARP_LEFT
                "sharp right" -> Maneuver.SHARP_RIGHT
                "uturn" -> Maneuver.UTURN
                else -> Maneuver.STRAIGHT
            }
        }
    }

    /** Không có mã kiểu rẽ: đọc câu chỉ dẫn tiếng Việt / tiếng Anh. */
    fun fromText(text: String): String =
        GuidanceParser.parse(text, null, null)?.maneuver?.takeIf { it != Maneuver.UNKNOWN } ?: Maneuver.STRAIGHT

    /** Bỏ thẻ HTML của html_instructions. */
    fun stripHtml(s: String): String =
        s.replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ").replace("&amp;", "&").replace(Regex("\\s+"), " ").trim()

    /** Lấy tên đường từ câu chỉ dẫn ("Rẽ trái vào Đường X" → "Đường X"). */
    fun streetFromText(text: String): String? =
        GuidanceParser.parse(text, null, null)?.street?.takeIf { it.isNotBlank() }
            ?: Regex("""(?:vào|onto|on|theo|về phía|toward|towards)\s+(.+)$""", RegexOption.IGNORE_CASE).find(text)
                ?.groupValues?.get(1)?.trim()?.trimEnd('.')
}
