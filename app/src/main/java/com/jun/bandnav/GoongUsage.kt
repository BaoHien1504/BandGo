package com.jun.bandnav

import android.content.Context

/**
 * Đếm request Goong cho từng chuyến: gồm cả lúc tìm điểm đến ngay trước khi đi và các lần tính lại đường.
 * Lưu trong máy nên app bị tắt giữa chừng vẫn không mất số đếm.
 */
object GoongUsage {
    /** Tìm địa điểm xong quá lâu mà không đi thì không tính vào chuyến sau. */
    private const val STALE_MS = 30 * 60_000L

    @Volatile private var ctx: Context? = null
    private var inTrip = false

    fun init(c: Context) { if (ctx == null) ctx = c.applicationContext }

    private fun sp(c: Context) = c.getSharedPreferences("goong", Context.MODE_PRIVATE)
    private fun read(c: Context): IntArray {
        val v = sp(c).getString("n", "").orEmpty().split(",").mapNotNull { it.toIntOrNull() }
        return IntArray(GoongCall.entries.size) { v.getOrElse(it) { 0 } }
    }
    private fun write(c: Context, n: IntArray) = sp(c).edit().putString("n", n.joinToString(",")).putLong("at", System.currentTimeMillis()).apply()

    @Synchronized fun count(call: GoongCall) {
        val c = ctx ?: return
        flushStale(c)
        write(c, read(c).also { it[call.ordinal]++ })
    }

    /** Các request cũ không thuộc chuyến nào: ghi riêng một dòng rồi đếm lại từ đầu. */
    private fun flushStale(c: Context) {
        if (inTrip || System.currentTimeMillis() - sp(c).getLong("at", 0L) < STALE_MS) return
        val old = read(c)
        GoongCost.text(old)?.let { Prefs(c).log(GoongCost.IDLE + it) }
        if (old.sum() > 0) write(c, IntArray(old.size))
    }

    @Synchronized fun tripStarted() {
        val c = ctx ?: return
        flushStale(c)
        inTrip = true
    }

    /** Hết chuyến: ghi số request và chi phí vào nhật ký. */
    @Synchronized fun tripEnded() {
        val c = ctx ?: return
        if (!inTrip) return
        inTrip = false
        val n = read(c)
        GoongCost.text(n)?.let { Prefs(c).log(GoongCost.TRIP + it) }
        write(c, IntArray(n.size))
    }
}
