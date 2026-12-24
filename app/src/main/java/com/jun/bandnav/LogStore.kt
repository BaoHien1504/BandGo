package com.jun.bandnav

import android.content.Context
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Nhật ký của app: thêm dòng từ luồng bất kỳ, đọc theo ngày (xem [LogFiles]). */
object LogStore {
    private val FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT)
    @Volatile private var files: LogFiles? = null

    /** Báo cho giao diện khi có dòng mới (gọi từ luồng bất kỳ). */
    @Volatile var onChange: (() -> Unit)? = null
    /** Tăng mỗi khi xóa, để trang Nhật ký biết phải đọc lại ngày cũ. */
    @Volatile var version = 0; private set

    @Synchronized
    private fun of(ctx: Context): LogFiles = files ?: run {
        val base = ctx.applicationContext.filesDir
        val old = File(base, "nhat-ky.txt")
        // Bản rất cũ: nằm trong cài đặt, mới trước, chỉ có giờ
        val sp = ctx.applicationContext.getSharedPreferences("bandnav", Context.MODE_PRIVATE)
        val s = sp.getString("log", "").orEmpty()
        if (s.isNotBlank()) try {
            if (!old.exists()) old.writeText(s.lines().filter { it.isNotBlank() }.asReversed().joinToString("") { it + "\n" })
            sp.edit().remove("log").apply()
        } catch (_: Exception) {}
        LogFiles(File(base, "nhat-ky"), old).also { files = it }
    }

    fun add(ctx: Context, msg: String) {
        val now = LocalDateTime.now()
        of(ctx).add(now.format(FMT) + "  " + msg.replace('\n', ' ').replace('\r', ' '), now.toLocalDate())
        onChange?.invoke()
    }

    fun days(ctx: Context): List<LocalDate> = of(ctx).days(LocalDate.now())
    fun read(ctx: Context, from: LocalDate, to: LocalDate): List<String> = of(ctx).read(from, to, LocalDate.now())
    fun readAll(ctx: Context): List<String> = read(ctx, LocalDate.MIN, LocalDate.MAX)

    fun delete(ctx: Context, from: LocalDate, to: LocalDate) {
        of(ctx).delete(from, to, LocalDate.now())
        synchronized(stats) { stats.keys.removeAll { it in from..to } }
        version++
        onChange?.invoke()
    }

    /** Số chuyến và số lỗi của một ngày, cho lịch chọn ngày. */
    class DayStat(val trips: Int, val errors: Int)
    private val stats = HashMap<LocalDate, DayStat>()

    /** Ngày cũ chỉ tính một lần; hôm nay thì tính lại vì còn đang ghi. */
    fun stat(ctx: Context, d: LocalDate): DayStat {
        if (d != LocalDate.now()) synchronized(stats) { stats[d] }?.let { return it }
        val g = LogBook.build(read(ctx, d, d))
        return DayStat(g.count { it.trip }, g.sumOf { x -> x.events.count { it.level == LogLevel.ERROR } })
            .also { synchronized(stats) { stats[d] = it } }
    }
}
