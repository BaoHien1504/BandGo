package com.jun.bandnav.band

/** Những gì các lệnh gửi lên band cần từ một phiên đã xác thực (để chạy thử được với band giả lập). */
interface BandIo {
    fun command(type: Int, subtype: Int, body: (PbWriter.() -> Unit)? = null)
    fun await(type: Int, subtype: Int, timeoutMs: Long): PbMessage?
    fun sendData(chunk: ByteArray): Int
    fun awaitAck(seq: Int, timeoutMs: Long): Boolean
    fun log(msg: String)
    /** false khi kết nối đã ngắt: thôi chờ band trả lời. */
    val alive: Boolean get() = true
}
