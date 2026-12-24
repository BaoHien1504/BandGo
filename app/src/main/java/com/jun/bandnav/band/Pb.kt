package com.jun.bandnav.band

import java.io.ByteArrayOutputStream

/**
 * Bộ ghi/đọc protobuf tối giản (chỉ những kiểu cần cho giao thức Xiaomi),
 * để khỏi phải kéo thư viện protobuf + trình biên dịch .proto vào app.
 */
class PbWriter {
    private val out = ByteArrayOutputStream()

    private fun varint(v: Long) {
        var x = v
        while (true) {
            if ((x and 0x7FL.inv()) == 0L) {
                out.write(x.toInt())
                return
            }
            out.write(((x and 0x7F) or 0x80).toInt())
            x = x ushr 7
        }
    }

    private fun tag(field: Int, wire: Int) = varint(((field shl 3) or wire).toLong())

    fun uint(field: Int, v: Long): PbWriter { tag(field, 0); varint(v); return this }
    fun uint(field: Int, v: Int): PbWriter = uint(field, v.toLong() and 0xFFFFFFFFL)

    fun bytes(field: Int, v: ByteArray): PbWriter {
        tag(field, 2); varint(v.size.toLong()); out.write(v); return this
    }

    fun string(field: Int, v: String): PbWriter = bytes(field, v.toByteArray(Charsets.UTF_8))
    fun message(field: Int, w: PbWriter): PbWriter = bytes(field, w.toByteArray())

    fun float(field: Int, v: Float): PbWriter {
        tag(field, 5)
        val b = java.lang.Float.floatToIntBits(v)
        out.write(b and 0xFF); out.write((b shr 8) and 0xFF)
        out.write((b shr 16) and 0xFF); out.write((b shr 24) and 0xFF)
        return this
    }

    fun toByteArray(): ByteArray = out.toByteArray()
}

/** Kết quả đọc: mỗi số trường -> danh sách giá trị (Long cho varint/fixed, ByteArray cho length-delimited). */
class PbMessage(private val fields: Map<Int, List<Any>>) {
    fun uint(field: Int): Long? = fields[field]?.firstOrNull() as? Long
    fun bytes(field: Int): ByteArray? = fields[field]?.firstOrNull() as? ByteArray
    fun string(field: Int): String? = bytes(field)?.toString(Charsets.UTF_8)
    fun message(field: Int): PbMessage? = bytes(field)?.let { Pb.parse(it) }
    fun has(field: Int) = fields.containsKey(field)
    /** Mọi giá trị dạng bytes của một trường lặp (repeated). */
    fun all(field: Int): List<ByteArray> = fields[field]?.filterIsInstance<ByteArray>().orEmpty()
    val fieldNumbers: Set<Int> get() = fields.keys
}

object Pb {
    fun parse(data: ByteArray): PbMessage {
        val map = LinkedHashMap<Int, MutableList<Any>>()
        var i = 0
        fun readVarint(): Long {
            var shift = 0
            var result = 0L
            while (true) {
                require(i < data.size) { "varint vượt quá dữ liệu" }
                val b = data[i++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                require(shift < 64) { "varint quá dài" }
            }
        }
        while (i < data.size) {
            val key = readVarint()
            val field = (key ushr 3).toInt()
            when ((key and 7).toInt()) {
                0 -> map.getOrPut(field) { ArrayList() }.add(readVarint())
                1 -> {
                    require(i + 8 <= data.size)
                    var v = 0L
                    for (k in 0 until 8) v = v or ((data[i + k].toLong() and 0xFF) shl (8 * k))
                    i += 8
                    map.getOrPut(field) { ArrayList() }.add(v)
                }
                2 -> {
                    val len = readVarint().toInt()
                    require(len >= 0 && i + len <= data.size) { "độ dài trường sai" }
                    map.getOrPut(field) { ArrayList() }.add(data.copyOfRange(i, i + len))
                    i += len
                }
                5 -> {
                    require(i + 4 <= data.size)
                    var v = 0L
                    for (k in 0 until 4) v = v or ((data[i + k].toLong() and 0xFF) shl (8 * k))
                    i += 4
                    map.getOrPut(field) { ArrayList() }.add(v)
                }
                else -> throw IllegalArgumentException("kiểu dây protobuf không hỗ trợ")
            }
        }
        return PbMessage(map)
    }
}
