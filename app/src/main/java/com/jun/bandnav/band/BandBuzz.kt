package com.jun.bandnav.band

/**
 * Bảo band rung mà không kèm thông báo: mượn lệnh "tìm band" (2/18, System(4).findDevice(5): 0 bắt đầu, 1 dừng),
 * cho rung một lúc ngắn rồi dừng.
 *
 * Đã thử trên Band 9 Pro (firmware 2.1.59): lệnh thử nhịp rung 2/59 không có tác dụng; thông báo gửi thẳng (7/0)
 * rồi xóa (7/1) thì rung nhưng khung thông báo nằm lại khá lâu.
 */
object BandBuzz {
    /** Báo rẽ (ms). */
    const val TURN = 900L
    /** Vào đường có camera (ms): ngắn hơn. */
    const val CAMERA = 500L

    /** Đã bảo rung mà chưa chắc đã bảo dừng được (mất kết nối giữa chừng): phải nối lại để dừng. */
    @Volatile var needStop = false; private set

    fun send(io: BandIo, ms: Long) {
        needStop = true
        io.command(2, 18) { message(4, PbWriter().uint(5, 0)) }
        io.log("→ Bảo band rung (${ms}ms)")
        val end = System.currentTimeMillis() + ms
        while (io.alive && System.currentTimeMillis() < end) Thread.sleep(20)
        stop(io)
    }

    fun stop(io: BandIo) {
        if (!io.alive) return
        io.command(2, 18) { message(4, PbWriter().uint(5, 1)) }
        io.await(2, 18, 300)
        if (io.alive) { needStop = false; io.log("→ Bảo band ngừng rung") }
    }
}
