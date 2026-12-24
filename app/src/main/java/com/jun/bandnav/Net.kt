package com.jun.bandnav

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** Thông tin chung cho mọi yêu cầu mạng của app. */
object Net {
    const val SOURCE_URL = "https://github.com/BaoHien1504/BandGo"
    const val PRIVACY_URL = "$SOURCE_URL/blob/main/PRIVACY.md"
    /** Các dịch vụ miễn phí yêu cầu app tự giới thiệu, để liên hệ được khi có sự cố. */
    const val AGENT = "BandGo (+$SOURCE_URL)"
    private const val MAX = 16 * 1024 * 1024

    /** Đọc hết, nhưng dừng nếu máy chủ trả về lớn bất thường (tránh hết bộ nhớ). */
    fun read(input: InputStream, max: Int = MAX): ByteArray = input.use {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = it.read(buf)
            if (n < 0) break
            if (out.size() + n > max) throw IOException("dữ liệu trả về quá lớn")
            out.write(buf, 0, n)
        }
        out.toByteArray()
    }

    fun text(input: InputStream): String = read(input).toString(Charsets.UTF_8)
}
