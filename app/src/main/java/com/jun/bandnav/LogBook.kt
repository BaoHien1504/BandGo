package com.jun.bandnav

import java.time.LocalDate

/** Một dòng nhật ký. [date] = null: dòng của bản cũ (chỉ lưu giờ, không lưu ngày). */
class LogLine(val date: LocalDate?, val sec: Int, val msg: String) {
    val hhmm: String get() = "%02d:%02d".format(java.util.Locale.ROOT, sec / 3600, sec / 60 % 60)
}

enum class LogLevel { INFO, DRIVE, OK, ERROR }

/** Một việc hiển thị trên trang Nhật ký, gom từ nhiều dòng. [details] là các dòng gốc, theo thứ tự thời gian. */
class LogEvent(val id: Long, val time: String, var title: String, var sub: String?, var level: LogLevel) {
    var drive = false
    var band = false
    val details = ArrayList<String>()

    internal var lastT = 0L
    internal var sent = false
    internal var note: String? = null
    internal var ms: Int? = null
    internal var retries = 0
    internal var authed = false
    internal var battery: String? = null
    internal var stats: String? = null
}

/** Một chuyến đi, hoặc nhóm các việc khác giữa hai chuyến. Việc cũ nhất đứng đầu. */
class LogGroup(val trip: Boolean, var dest: String?, val date: LocalDate?) {
    val events = ArrayList<LogEvent>()
    val span: String get() = events.first().time.let { a -> events.last().time.let { b -> if (a == b) a else "$a – $b" } }
}

/**
 * Đọc nhật ký dạng dòng thành các chuyến và các việc dễ đọc.
 * Dòng không nhận ra không bao giờ bị bỏ: nằm trong chi tiết của việc đang diễn ra, hoặc thành một việc riêng.
 */
object LogBook {
    /** Đầu dòng đánh dấu bắt đầu một chuyến. */
    const val TRIP_MARK = "▶ Chuyến tới "

    private val DATED = Regex("""^(\d{4})-(\d\d)-(\d\d) (\d\d):(\d\d):(\d\d)  (.*)$""")
    private val OLD = Regex("""^(\d\d):(\d\d):(\d\d)  (.*)$""")

    fun parseLine(s: String): LogLine? {
        DATED.find(s)?.destructured?.let { (y, mo, d, h, mi, se, m) ->
            val date = try { LocalDate.of(y.toInt(), mo.toInt(), d.toInt()) } catch (e: Exception) { null }
            return LogLine(date, h.toInt() * 3600 + mi.toInt() * 60 + se.toInt(), m)
        }
        OLD.find(s)?.destructured?.let { (h, mi, se, m) -> return LogLine(null, h.toInt() * 3600 + mi.toInt() * 60 + se.toInt(), m) }
        return null
    }

    private val LABELS = listOf(
        "RẼ TRÁI", "RẼ PHẢI", "CHẾCH TRÁI", "CHẾCH PHẢI", "QUẸO GẮT TRÁI", "QUẸO GẮT PHẢI", "QUAY ĐẦU", "VÒNG XOAY", "ĐI THẲNG",
        "ĐẾN NƠI", "GIỮ BÊN TRÁI", "GIỮ BÊN PHẢI", "NHẬP LÀN", "LỐI RA TRÁI", "LỐI RA PHẢI", "LÊN PHÀ", "TIẾP TỤC",
    )
    private val DIST = Regex("""^(\d[\d.,]*\s?(?:km|m))(?:\s+|$)""")

    /** "RẼ PHẢI 150 m Lê Lợi" → "Rẽ phải vào Lê Lợi · 150 m". */
    fun pretty(s: String): String {
        val label = LABELS.firstOrNull { s == it || s.startsWith("$it ") } ?: return s
        var rest = s.removePrefix(label).trim()
        val dist = DIST.find(rest)?.also { rest = rest.substring(it.range.last + 1).trim() }?.groupValues?.get(1)
        val word = label.lowercase().replaceFirstChar { it.uppercase() }
        val head = when {
            rest.isEmpty() -> word
            label == "ĐẾN NƠI" -> "Sắp đến $rest"
            label.startsWith("RẼ") || label.startsWith("CHẾCH") || label.startsWith("QUẸO") -> "$word vào $rest"
            else -> "$word · $rest"
        }
        return head + (dist?.let { " · $it" } ?: "")
    }

    private val START = Regex("""^Tự dẫn đường: (?:đổi sang )?(.+?) · (\d[\d,.]*\s?km · .*)$""")
    private val GUIDE = Regex("""^(?:Maps|Dẫn đường): (.+?) · (.+?)(?: · sau đó: (.*))?$""")
    private val FACE = Regex("""^Mặt đồng hồ \d+ KB""")
    private val COST = Regex("""^Goong (chuyến này|ngoài chuyến đi): (\d+ request), (khoảng [\d.]+đ) \((.*)\)$""")
    private val MS = Regex("""\((\d+) ms\)""")
    private val SOURCE_ERR = Regex("""^(Vietmap|Goong|Valhalla) lỗi \((.*)\)(.*)$""")
    private val OFF = Regex("""[Ll]ệch lộ trình (\d+)\s?m""")

    private val TECH = listOf(
        "→", "←", "✓ Đã mở kết nối", "✓ Đã xác thực", "✓ Gửi mặt", "Kết nối tới", "Đã đóng kết nối", "Kết nối bị ngắt", "SPP ", "Band ",
        "Gói v", "Bỏ qua ", "Mặt ", "Lệnh xác thực", "Không giải mã", "Nhận gói", "Không đọc được lệnh", "Gửi lỗi, thử lại", "Ngã rẽ tới có ", "Không đọc được hình ngã rẽ",
    )
    /** Dòng chỉ để dò lỗi kết nối: bỏ được khi nhật ký đã cũ mà trang Nhật ký vẫn hiện đủ các việc. */
    private val DROP = listOf(
        "→ ", "← ", "SPP ", "Gói v", "Bỏ qua ", "Kết nối tới", "✓ Đã mở kết nối", "Vietmap: ", "Tải sẵn bản đồ", "Đã tải sẵn bản đồ", "Ngã rẽ tới có ", "Không đọc được hình ngã rẽ",
    )
    fun isTechnical(line: String): Boolean {
        val m = parseLine(line)?.msg ?: return false
        return !m.startsWith("← Pin: ") && DROP.any { m.startsWith(it) }
    }
    private val SINGLE_ERR = listOf(
        "Tự dẫn đường: GPS", "Tự dẫn đường: chưa", "Tự dẫn đường: không", "Tìm đường lỗi", "Không đọc được liên kết", "Không mở được liên kết", "Không mở được khóa đã lưu",
        "Chạy thử lỗi", "Thử giới hạn tốc độ lỗi", "Không hiện được màn hình đến nơi",
    )
    private val SINGLE = listOf(
        "Nhận từ Google Maps", "Tên đường: ", "Biển tốc độ: ", "Camera phạt nguội", "Đường có camera", "Vào đường có camera", "Sắp tới camera", "Báo sớm chỗ tách làn", "Đứng yên ", "Sắp vào hầm Thủ Thiêm", "Đã lưu", "Đã mã hóa khóa", "Đã xóa lộ trình", "Đã xóa khóa", "Đã tắt", "Cảnh báo: ", "Thành phố hiện tại: ", "Đã chọn", "Chọn tuyến để mô phỏng", "Dùng lại tuyến vừa tìm", "✓ Tìm thấy auth key", "✓ Đã chọn auth key", "Đã bật quyền",
        "Chạy thử: ", "Thử giới hạn tốc độ: ", "Google Maps dẫn đường lại", "Chưa có lộ trình", "Hết dẫn đường quá 3 phút", "Dẫn đường bằng Google Maps",
    )

    private fun secs(ms: Int) = "%.1f giây".format(java.util.Locale.ROOT, ms / 1000.0).replace('.', ',')
    private val UNIT = Regex("""(\d) (km/h|km|m)(?![\p{L}/])""")
    /** Ghi liền đơn vị: "300 m" → "300m" (nhật ký bản cũ ghi cách). */
    private fun tight(s: String) = s.replace(UNIT, "$1$2")
    private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }

    /** Việc cách nhau quá lâu thì không còn liên quan. */
    private const val STALE = 120L

    /**
     * @param lines các dòng theo thứ tự thời gian (cũ trước).
     * @param now giờ hiện tại (giây, giờ địa phương), để biết việc đang làm dở có còn chạy không.
     * @return các nhóm, cũ trước.
     */
    fun build(lines: List<String>, now: Long = Long.MAX_VALUE): List<LogGroup> = Builder().run(lines, now)

    private class Builder {
        private val groups = ArrayList<LogGroup>()
        private var grp: LogGroup? = null
        private var cur: LogEvent? = null
        /** Lần gửi ảnh đang chạy. */
        private var sending: LogEvent? = null
        /** Việc đang giữ kết nối band (kiểm tra, gửi thử, trả mặt, kết thúc chuyến). */
        private var link: LogEvent? = null
        private var section: LogEvent? = null
        /** Chỉ dẫn mới nhất chưa gửi lên band. */
        private var unsent: LogEvent? = null
        private var reroute: LogEvent? = null
        private var end: LogEvent? = null
        private var endedAt: Long? = null
        private var lastNav: String? = null
        private var t = 0L
        private var line = LogLine(null, 0, "")
        private val ids = HashSet<Long>()
        private var listener = false

        fun run(lines: List<String>, now: Long): List<LogGroup> {
            var prev: LogLine? = null
            var day = 0L
            for (s in lines) {
                val l = parseLine(s) ?: LogLine(prev?.date, prev?.sec ?: 0, s)
                if (l.msg.isBlank()) continue
                val p = prev
                val last = t
                if (l.date != null) t = l.date.toEpochDay() * 86400 + l.sec
                else {
                    if (p != null && p.date == null && l.sec < p.sec - 43200) day++
                    t = day * 86400 + l.sec
                }
                line = l
                if (p != null && t - last > STALE) { sending = null; link = null; section = null; unsent = null; reroute = null }
                boundary(l, p, last)
                handle(l.msg)
                prev = l
            }
            for (g in groups) for (e in g.events) { e.title = tight(e.title); e.sub = e.sub?.let { tight(it) } }
            // App bị tắt giữa chừng: đừng hiện "Đang gửi…" mãi
            for (g in groups) for (e in g.events) if (e.sub?.startsWith("Đang ") == true) {
                val alive = (e === sending || e === section || e === reroute) && now - e.lastT <= STALE
                if (!alive) e.sub = "Chưa rõ kết quả"
            }
            return groups.filter { it.events.isNotEmpty() }
        }

        /** Rời khỏi chuyến đã xong, hoặc sang ngày mới. */
        private fun boundary(l: LogLine, p: LogLine?, last: Long) {
            val g = grp ?: return
            if (g.trip) {
                val e = endedAt
                val done = e != null && (t - e > STALE || l.msg.startsWith("── "))
                if (done || t - last > 1800) open(false, null)
            } else if (p != null && p.date != l.date) open(false, null)
        }

        private fun open(trip: Boolean, dest: String?) {
            grp = LogGroup(trip, dest, line.date).also { groups += it }
            cur = null; unsent = null; reroute = null; end = null; endedAt = null
            if (trip) lastNav = null
        }

        private fun openTrip(dest: String?) {
            // Dẫn đường lại tới cùng chỗ (Google Maps tắt rồi bật): vẫn là một chuyến
            val old = groups.lastOrNull { it.events.isNotEmpty() || it === grp }
            if (old != null && old === grp && old.trip && (dest == null || old.dest == null || old.dest == dest)) {
                if (old.dest == null) old.dest = dest
                if (endedAt != null) { endedAt = null; end = null }
                return
            }
            open(true, dest)
        }

        private fun event(title: String, sub: String?, level: LogLevel, raw: Boolean = false): LogEvent {
            val g = grp ?: run { open(false, null); grp!! }
            var id = t * 1000
            while (!ids.add(id)) id++
            val e = LogEvent(id, line.hhmm, title, sub, level)
            e.drive = g.trip
            e.lastT = t
            if (raw) e.details += line.msg
            g.events += e
            cur = e
            return e
        }

        private fun detail(e: LogEvent) { e.details += line.msg; e.lastT = t }

        /** "Tiêu đề: nội dung" → một việc riêng. */
        private fun single(msg: String, level: LogLevel) {
            val m = msg.removePrefix("✓").trim().removePrefix("Tự dẫn đường: ")
            val i = m.indexOf(": ")
            if (i in 1..45) event(cap(m.substring(0, i)), cap(m.substring(i + 2)), level) else event(cap(m), null, level)
        }

        private fun handle(msg: String) {
            if (msg.startsWith(TRIP_MARK)) { openTrip(msg.removePrefix(TRIP_MARK).trim().ifBlank { null }); return }
            // Bấm "Bắt đầu dẫn đường": ngay sau đó có dòng bắt đầu chuyến, không cần hiện hai lần
            if (msg.startsWith("Tự dẫn đường tới ")) return
            START.find(msg)?.let {
                val g = grp
                if (g == null || !g.trip || g.dest == null || g.events.isNotEmpty()) openTrip(it.groupValues[1])
                event("Bắt đầu dẫn đường", it.groupValues[2], LogLevel.DRIVE)
                return
            }
            GUIDE.find(msg)?.let {
                if (grp?.trip != true || endedAt != null) openTrip(null)
                val (d, what, then) = it.destructured
                lastNav = cap(what) + if (d == "?") "" else " · $d"
                unsent = event(lastNav!!, then.ifBlank { null }?.let { x -> "Sau đó: $x" }, LogLevel.DRIVE, raw = true)
                return
            }
            // Nhật ký bản cũ ghi dòng này mỗi lần máy nối lại dịch vụ: chỉ hiện lần đầu
            if (msg.startsWith("Đã bật quyền đọc thông báo")) {
                if (listener) return
                listener = true
            }
            val note = when {
                msg.startsWith("Báo trước: mốc") -> "Báo trước theo tốc độ" + msg.substringAfter("theo tốc độ", "")
                msg.startsWith("Qua mốc") -> msg.substringBefore(", cập nhật")
                else -> null
            }
            if (note != null) {
                val e = unsent ?: event(lastNav ?: "Cập nhật band", null, LogLevel.DRIVE).also { unsent = it }
                e.note = note; detail(e)
                return
            }
            val inTest = section?.title == "Gửi thử lên band"
            if (FACE.containsMatchIn(msg) && !inTest) {
                val e = unsent ?: event(lastNav ?: "Cập nhật band", null, LogLevel.DRIVE)
                unsent = null; sending = e
                e.band = true; e.sent = true; e.sub = "Đang gửi lên band…"
                detail(e)
                return
            }
            when {
                msg.startsWith("Đã hiện lên band: ") -> {
                    val shown = pretty(msg.removePrefix("Đã hiện lên band: "))
                    val e = sending ?: event(shown, null, LogLevel.DRIVE)
                    e.title = shown; e.level = LogLevel.DRIVE; e.band = true
                    val took = e.ms?.let { secs(it) }
                    val n = e.note
                    e.sub = listOfNotNull(
                        n ?: ("Đã gửi lên band" + (took?.let { " trong $it" } ?: "")),
                        if (n != null) (took?.let { "gửi trong $it" } ?: "đã gửi") else null,
                        if (e.retries > 0) "thử lại ${e.retries} lần" else null,
                    ).joinToString(" · ")
                    detail(e); sending = null
                }
                msg.startsWith("Không gửi được lên band") -> {
                    val e = sending ?: event("", null, LogLevel.ERROR)
                    val what = e.title
                    e.title = "Không gửi được lên band"; e.level = LogLevel.ERROR; e.band = true
                    e.sub = listOf(what, msg.substringAfter(": ", "")).filter { it.isNotBlank() }.joinToString(" · ")
                    detail(e); sending = null
                }
                msg.startsWith("Có chỉ dẫn mới hơn") -> {
                    val e = sending ?: cur ?: event("Bỏ một lần gửi", null, LogLevel.INFO)
                    e.level = LogLevel.INFO; e.sub = if (msg.endsWith("đã đến nơi")) "Bỏ qua, đã đến nơi" else "Gửi lỗi, đã có chỉ dẫn mới hơn nên bỏ qua"
                    detail(e); sending = null
                }
                msg.startsWith("Màn hình gần như không đổi") -> onUnsent("Màn hình không đổi, không cần gửi lại", null)
                msg.startsWith("Đã dừng dẫn đường, bỏ ảnh") -> onUnsent("Đã dừng dẫn đường, không gửi nữa", null)
                msg.startsWith("Chưa trả được mặt đồng hồ") -> end?.let { detail(it) }
                msg.startsWith("Chưa chọn band hoặc") -> onUnsent("Chưa chọn band hoặc chưa có khóa band", LogLevel.ERROR)
                msg.startsWith("Không dựng được mặt đồng hồ") -> onUnsent(msg, LogLevel.ERROR)
                msg.startsWith("Chạy thử (không gửi lên band): hết") -> finish("Hết chạy thử", LogLevel.OK)
                msg.startsWith("Chạy thử (không gửi lên band)") -> onUnsent("Chạy thử, không gửi lên band", null)

                msg.startsWith("Tự dẫn đường: đã đến nơi") || msg.startsWith("Đã đến nơi,") -> finish("Đã đến nơi", LogLevel.OK)
                msg.startsWith("Tự dẫn đường: đã dừng") -> finish("Đã dừng dẫn đường", LogLevel.INFO)
                msg.startsWith("Hết dẫn đường: ") -> finish("Hết dẫn đường", LogLevel.INFO)
                msg.startsWith("Đã hiện màn hình đến nơi") -> {
                    val e = end ?: event("Đã đến nơi", null, LogLevel.OK)
                    e.stats = msg.substringAfter(": ", "").split(", ").filter { it != "?" && it.isNotBlank() }.joinToString(" · ").ifBlank { null }
                    e.sub = e.stats; e.level = LogLevel.OK; detail(e)
                }
                msg.startsWith("Hết dẫn đường, đã trả lại") -> {
                    val e = end ?: event("Hết dẫn đường", null, LogLevel.OK)
                    e.sub = listOfNotNull(e.stats, "đã trả lại mặt đồng hồ cũ").joinToString(" · ").replaceFirstChar { it.uppercase() }
                    e.level = LogLevel.OK; e.band = true; detail(e); link = null
                }
                msg.startsWith("Hết dẫn đường nhưng chưa trả lại") -> {
                    event("Chưa trả lại được mặt đồng hồ cũ", msg.substringAfter(": ", "").ifBlank { null }, LogLevel.ERROR).band = true
                    link = null
                }

                msg.startsWith("── Kiểm tra kết nối") -> section("Kiểm tra kết nối", "Đang kết nối…")
                msg.startsWith("── Thử khóa") -> section("Thử khóa band", "Đang thử…")
                msg.startsWith("── Rung thử") -> section("Rung thử", "Đang gửi…")
                msg.startsWith("── Gửi thử") -> section("Gửi thử lên band", "Đang gửi…")
                msg.startsWith("── Trả lại") -> section("Trả lại mặt đồng hồ cũ", "Đang trả lại…")

                msg.startsWith("Lệch lộ trình") || msg.startsWith("Tự dẫn đường: lệch") || msg.startsWith("Tính lại lộ trình") -> {
                    val off = OFF.find(msg)?.groupValues?.get(1)
                    reroute = event(off?.let { "Lệch lộ trình ${it}m" } ?: "Tính lại lộ trình", if (off == null) cap(msg.substringAfter(": ", "")).ifBlank { null } else "Đang tìm đường mới…", LogLevel.INFO, raw = true)
                }
                msg.startsWith("Đã tính lại lộ trình") -> {
                    val e = reroute ?: event("Tính lại lộ trình", null, LogLevel.INFO)
                    val tail = msg.substringAfter(" · ", "")
                    e.sub = "Đã tìm đường mới" + (if (tail.isBlank()) "" else " · $tail"); e.level = LogLevel.DRIVE
                    detail(e); reroute = null
                }
                msg.startsWith("Không tính lại được lộ trình") -> {
                    val e = reroute ?: event("Tính lại lộ trình", null, LogLevel.ERROR)
                    e.sub = "Không tìm được đường mới" + msg.substringAfter(": ", "").let { if (it.isBlank()) "" else ": $it" }
                    e.level = LogLevel.ERROR; detail(e); reroute = null
                }
                // Trong lúc tính lại đường: gộp vào sự kiện "Lệch lộ trình"
                msg.startsWith("Tìm đường xe máy: ") -> reroute?.let { detail(it) } ?: single(msg, LogLevel.INFO)
                COST.containsMatchIn(msg) -> {
                    val (whose, n, cost, parts) = COST.find(msg)!!.destructured
                    event((if (whose == "chuyến này") "Chi phí Goong" else "Goong khi không đi") + ": $cost", "$n: $parts", LogLevel.INFO)
                }
                SOURCE_ERR.containsMatchIn(msg) -> {
                    val m = SOURCE_ERR.find(msg)!!
                    event("${m.groupValues[1]} lỗi", m.groupValues[2] + m.groupValues[3], LogLevel.ERROR)
                }
                SINGLE_ERR.any { msg.startsWith(it) } -> single(msg, LogLevel.ERROR)
                SINGLE.any { msg.startsWith(it) } -> single(msg, LogLevel.INFO)
                msg.startsWith("✗") -> {
                    val why = msg.removePrefix("✗").trim().removePrefix("Lỗi: ")
                    val e = sending ?: link ?: cur?.takeIf { t - it.lastT <= STALE }
                    if (e == null) event(cap(why), null, LogLevel.ERROR)
                    else {
                        detail(e)
                        e.level = LogLevel.ERROR; e.sub = cap(why)
                    }
                }
                else -> other(msg)
            }
        }

        private fun other(msg: String) {
            val tech = TECH.any { msg.startsWith(it) }
            val e = (if (tech) sending ?: link else null) ?: cur?.takeIf { t - it.lastT <= STALE }
            if (e == null) {
                // Dòng kết nối lẻ (phần đầu nhật ký đã bị cắt bớt): gom lại, chờ dòng kết quả
                if (tech) sending = event("Kết nối band", null, LogLevel.INFO, raw = true).also { it.band = true }
                else event(cap(msg), null, LogLevel.INFO)
                return
            }
            detail(e)
            if (!tech) return
            e.band = true
            when {
                msg.startsWith("Kết nối tới") -> e.authed = false
                msg.startsWith("✓ Đã xác thực") -> e.authed = true
                msg.startsWith("✓ Gửi mặt") || msg.startsWith("Band ngắt kết nối sau khi chuyển") -> e.ms = MS.find(msg)?.groupValues?.get(1)?.toIntOrNull()
                msg.startsWith("← Pin: ") -> e.battery = msg.removePrefix("← Pin: ")
                msg.startsWith("Gửi lỗi, thử lại") -> { e.retries++; e.level = LogLevel.DRIVE; e.sub = "Gửi lỗi, đang thử lại…" }
                msg.startsWith("Đã đóng kết nối") && e === section && e.authed -> when (e.title) {
                    "Kiểm tra kết nối" -> { e.level = LogLevel.OK; e.sub = "Kết nối được" + (e.battery?.let { " · pin $it" } ?: "") }
                    "Thử khóa band" -> { e.level = LogLevel.OK; e.sub = "Đã tìm được khóa đúng" }
                    "Rung thử" -> { e.level = LogLevel.OK; e.sub = "Đã gửi lệnh rung" }
                    "Gửi thử lên band" -> e.ms?.let { e.level = LogLevel.OK; e.sub = "Đã gửi trong ${secs(it)}" }
                    else -> { e.level = LogLevel.OK; e.sub = "Đã trả lại" }
                }
            }
        }

        private fun section(title: String, sub: String) {
            section = event(title, sub, LogLevel.INFO).also { it.band = true; link = it }
        }

        private fun onUnsent(sub: String, level: LogLevel?) {
            val e = unsent ?: event(lastNav ?: "Cập nhật band", null, LogLevel.DRIVE)
            unsent = null
            e.sub = sub
            if (level != null) e.level = level
            detail(e)
        }

        private fun finish(title: String, level: LogLevel) {
            val e = end
            if (e != null) { detail(e); return }
            end = event(title, null, level, raw = true).also { link = it }
            if (grp?.trip == true) endedAt = t
        }
    }
}
