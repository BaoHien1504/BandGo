package com.jun.bandnav.band

/**
 * Bảo band rung mà không kèm thông báo: mượn lệnh "tìm band" (2/18, System(4).findDevice(5): 0 bắt đầu, 1 dừng),
 * cho rung một lúc ngắn rồi dừng.
 *
 * Đã thử trên Band 9 Pro (firmware 2.1.59): lệnh thử nhịp rung 2/59 không có tác dụng; thông báo gửi thẳng (7/0)
 * rồi xóa (7/1) thì rung nhưng khung thông báo nằm lại khá lâu.
 */
object BandBuzz {
    /** Số nhịp nhiều nhất cho mỗi lần báo. */
    const val MAX = 3

    /** Báo rẽ: thời gian rung, nghỉ, rung… (ms). Nhiều nhịp thì mỗi nhịp ngắn lại để cả lần báo không kéo dài. */
    fun turn(pulses: Int): LongArray = when (pulses) { 2 -> even(2, 400, 350); 3 -> even(3, 300, 350); else -> longArrayOf(900) }

    /** Camera: ngắn hơn báo rẽ. */
    fun camera(pulses: Int): LongArray = when (pulses) { 2 -> even(2, 250, 350); 3 -> even(3, 250, 350); else -> longArrayOf(500) }

    private fun even(n: Int, on: Long, off: Long) = LongArray(n * 2 - 1) { if (it % 2 == 0) on else off }

    /** Đã bảo rung mà chưa chắc đã bảo dừng được (mất kết nối giữa chừng): phải nối lại để dừng. */
    @Volatile var needStop = false; private set

    /** [pattern]: rung, nghỉ, rung… (ms). */
    fun send(io: BandIo, pattern: LongArray) {
        needStop = true
        val n = (pattern.size + 1) / 2
        io.log("→ Bảo band rung ($n nhịp, ${pattern.sum()}ms)")
        // Tính theo mốc chung, để một lệnh gửi chậm không đẩy lùi các nhịp sau
        var at = System.currentTimeMillis()
        for ((i, ms) in pattern.withIndex()) {
            if (!io.alive) break
            io.command(2, 18) { message(4, PbWriter().uint(5, i % 2)) }
            at += ms
            while (io.alive && System.currentTimeMillis() < at) Thread.sleep(10)
        }
        // Bỏ các câu trả lời của những nhịp trước, để [stop] chờ đúng câu trả lời của lệnh dừng cuối
        for (i in pattern.indices) io.await(2, 18, 5) ?: break
        stop(io)
    }

    fun stop(io: BandIo) {
        if (!io.alive) return
        io.command(2, 18) { message(4, PbWriter().uint(5, 1)) }
        io.await(2, 18, 300)
        if (io.alive) { needStop = false; io.log("→ Bảo band ngừng rung") }
    }
}
