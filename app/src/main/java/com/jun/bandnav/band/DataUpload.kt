package com.jun.bandnav.band

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.CRC32

/**
 * Gửi file lên band qua luồng data upload (lệnh 22/0 rồi các gói trên kênh dữ liệu),
 * theo Gadgetbridge XiaomiDataUploadService. Dùng để gửi mặt đồng hồ (loại 16).
 */
object DataUpload {
    const val TYPE_UPLOAD = 22
    const val UPLOAD_START = 0

    /**
     * Gửi một file lên band qua luồng data upload (22/0 rồi các gói trên kênh dữ liệu).
     * kind: 64 = app, 16 = mặt đồng hồ.
     * @return null nếu gửi xong, ngược lại là thông báo lỗi.
     */
    fun upload(io: BandIo, kind: Int, data: ByteArray, progress: (Int) -> Unit): String? {
        val md5 = MessageDigest.getInstance("MD5").digest(data)
        io.command(TYPE_UPLOAD, UPLOAD_START) {
            message(24, PbWriter().message(1, PbWriter()
                .uint(1, kind)
                .bytes(2, md5)
                .uint(3, data.size)))
        }
        val ackMsg = io.await(TYPE_UPLOAD, UPLOAD_START, 10_000) ?: return "Band không mở luồng gửi file"
        val ack = ackMsg.message(24)?.message(2)
        val resume = ack?.uint(4) ?: 0L
        val unknown2 = ack?.uint(2) ?: 0L
        if (unknown2 != 0L || resume != 0L) return "Band trả lời luồng gửi file bất thường ($unknown2/$resume)"
        val chunkSize = (ack?.uint(5)?.toInt() ?: 2048).coerceIn(256, 16384)
        io.log("← Band sẵn sàng nhận file, mỗi gói $chunkSize byte")

        // 3. Gửi file: 0 | loại | md5 | độ dài | dữ liệu | crc32
        val head = ByteBuffer.allocate(2 + 16 + 4).order(ByteOrder.LITTLE_ENDIAN)
            .put(0).put(kind.toByte()).put(md5).putInt(data.size).array()
        val body = head + data
        val crc = CRC32().apply { update(body) }.value
        val payload = body + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(crc.toInt()).array()

        val partSize = chunkSize - 6 // chừa 2 byte kênh/opcode + 4 byte tổng/số thứ tự (như AstroBox, an toàn hơn)
        val total = (payload.size + partSize - 1) / partSize
        for (i in 0 until total) {
            val from = i * partSize
            val to = minOf(from + partSize, payload.size)
            val chunk = ByteBuffer.allocate(4 + to - from).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(total.toShort()).putShort((i + 1).toShort()).put(payload, from, to - from).array()
            val seq = io.sendData(chunk)
            if (seq >= 0 && !io.awaitAck(seq, 5000)) return "Band không xác nhận gói ${i + 1}/$total"
            progress(((i + 1) * 100) / total)
        }
        io.log("→ Đã gửi $total gói")
        return null
    }
}
