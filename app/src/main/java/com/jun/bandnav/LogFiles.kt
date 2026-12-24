package com.jun.bandnav

import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Nhật ký lưu mỗi ngày một file "2026-12-23.txt", dòng cũ trước. Giữ [KEEP_DAYS] ngày; ngày cũ hơn [FULL_DAYS] thì
 * bỏ các dòng kỹ thuật kết nối band. Không dùng API Android nên kiểm tra được trên máy tính.
 * Ngày đang ghi nằm sẵn trong bộ nhớ; mọi việc đọc ghi file đi qua một luồng nên không lẫn vào nhau.
 */
class LogFiles(private val dir: File, private val legacy: File? = null) {
    companion object {
        const val KEEP_DAYS = 30L
        const val FULL_DAYS = 7L
        /** Một ngày tối đa chừng này dòng (khoảng 12 chuyến), quá thì bỏ dòng cũ nhất. */
        const val MAX_LINES = 12_000
        private const val SLACK = 1_000
        private val NAME = Regex("""^(\d{4}-\d\d-\d\d)\.txt$""")
    }

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "nhat-ky").apply { isDaemon = true } }
    private var day: LocalDate? = null
    private var cur = ArrayList<String>()
    private var ready = false

    private fun file(d: LocalDate) = File(dir, "$d.txt")
    private fun <T> onIo(f: () -> T): T = io.submit(Callable { f() }).get()
    private fun readFile(d: LocalDate): ArrayList<String> {
        val out = ArrayList<String>()
        try { file(d).takeIf { it.exists() }?.forEachLine { if (it.isNotBlank()) out += it } } catch (_: Exception) {}
        return out
    }
    /** Ghi ra file tạm rồi đổi tên: đang ghi mà app bị tắt cũng không mất file cũ. */
    private fun writeFile(d: LocalDate, lines: List<String>) {
        val tmp = File(dir, "$d.tmp")
        tmp.bufferedWriter().use { w -> for (l in lines) { w.write(l); w.write("\n") } }
        val f = file(d)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }
    private fun listDays(): List<LocalDate> =
        dir.listFiles().orEmpty().filter { it.length() > 0 }.mapNotNull { f -> NAME.find(f.name)?.let { try { LocalDate.parse(it.groupValues[1]) } catch (_: Exception) { null } } }.sorted()

    @Synchronized
    private fun open(today: LocalDate) {
        if (!ready) { onIo { dir.mkdirs(); migrate(today) }; ready = true }
        if (day == today) return
        cur = onIo { readFile(today) }
        day = today
        io.execute { try { tidy(today) } catch (_: Exception) {} }
    }

    /** Bản cũ: tất cả trong một file, có thể có dòng chỉ ghi giờ (không ngày) ở đầu. */
    private fun migrate(today: LocalDate) {
        val f = legacy?.takeIf { it.exists() } ?: return
        try {
            val groups = LinkedHashMap<LocalDate, ArrayList<String>>()
            var d: LocalDate? = null
            val undated = ArrayList<String>()
            f.forEachLine { l ->
                if (l.isBlank()) return@forEachLine
                val at = LogBook.parseLine(l)?.date
                if (at != null) d = at
                val k = d
                if (k == null) undated += l else groups.getOrPut(k) { ArrayList() } += l
            }
            if (undated.isNotEmpty()) groups.getOrPut(groups.keys.minOrNull() ?: today) { ArrayList() }.addAll(0, undated)
            for ((k, ls) in groups) writeFile(k, ls + readFile(k))
            // Chỉ bỏ file cũ khi mọi ngày đã ghi xong
            if (groups.keys.all { file(it).exists() }) f.delete()
        } catch (_: Exception) {}
    }

    /** Xóa ngày quá hạn, thu gọn ngày cũ (mỗi ngày một lần: đánh dấu bằng file .gon). */
    private fun tidy(today: LocalDate) {
        for (d in listDays()) {
            val age = ChronoUnit.DAYS.between(d, today)
            val mark = File(dir, "$d.gon")
            if (age > KEEP_DAYS) { file(d).delete(); mark.delete() }
            else if (age > FULL_DAYS && !mark.exists()) {
                val l = readFile(d); val s = l.filterNot { LogBook.isTechnical(it) }
                if (s.size < l.size && s.isNotEmpty()) writeFile(d, s)
                mark.createNewFile()
            }
        }
    }

    @Synchronized
    fun add(line: String, today: LocalDate) {
        open(today)
        cur += line
        if (cur.size > MAX_LINES + SLACK) {
            cur.subList(0, cur.size - MAX_LINES).clear()
            val copy = ArrayList(cur)
            io.execute { try { writeFile(today, copy) } catch (_: Exception) {} }
        } else io.execute { try { file(today).appendText(line + "\n") } catch (_: Exception) {} }
    }

    /** Các ngày có nhật ký, cũ trước. */
    @Synchronized
    fun days(today: LocalDate): List<LocalDate> {
        open(today)
        val l = onIo { listDays() }
        return if (cur.isNotEmpty() && today !in l) (l + today).sorted() else l
    }

    /** Các dòng từ ngày [from] tới hết ngày [to], cũ trước. */
    fun read(from: LocalDate, to: LocalDate, today: LocalDate): List<String> {
        val now = synchronized(this) { open(today); if (today in from..to) ArrayList(cur) else null }
        val out = ArrayList<String>()
        for (d in days(today)) if (d in from..to) out += if (d == today && now != null) now else onIo { readFile(d) }
        return out
    }

    @Synchronized
    fun delete(from: LocalDate, to: LocalDate, today: LocalDate) {
        open(today)
        if (today in from..to) cur = ArrayList()
        onIo { for (d in listDays()) if (d in from..to) { file(d).delete(); File(dir, "$d.gon").delete() } }
    }
}

/** Chuyển khoảng ngày trên trang Nhật ký. */
object LogRange {
    private val WD = listOf("Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy", "Chủ Nhật")
    fun weekday(d: LocalDate) = WD[d.dayOfWeek.value - 1]
    fun dm(d: LocalDate, today: LocalDate) = "%02d/%02d".format(java.util.Locale.ROOT, d.dayOfMonth, d.monthValue) + if (d.year != today.year) "/${d.year}" else ""

    fun label(f: LocalDate, t: LocalDate, today: LocalDate) = when {
        f != t -> "${dm(f, today)} – ${dm(t, today)}"
        f == today -> "Hôm nay, ${dm(f, today)}"
        f == today.minusDays(1) -> "Hôm qua, ${dm(f, today)}"
        else -> "${weekday(f)}, ${dm(f, today)}"
    }

    /** Lùi: một ngày thì tới ngày gần nhất có nhật ký; một khoảng thì lùi cả khoảng. null = hết. */
    fun prev(f: LocalDate, t: LocalDate, days: List<LocalDate>): Pair<LocalDate, LocalDate>? {
        val d = days.lastOrNull { it < f } ?: return null
        if (f == t) return d to d
        val n = ChronoUnit.DAYS.between(f, t) + 1
        return f.minusDays(n) to t.minusDays(n)
    }

    fun next(f: LocalDate, t: LocalDate, days: List<LocalDate>, today: LocalDate): Pair<LocalDate, LocalDate>? {
        if (t >= today) return null
        if (f == t) return (days.firstOrNull { it > t && it <= today } ?: today).let { it to it }
        val n = ChronoUnit.DAYS.between(f, t) + 1
        val e = minOf(t.plusDays(n), today)
        return e.minusDays(n - 1) to e
    }
}
