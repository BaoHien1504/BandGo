package com.jun.bandnav

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * Ghi PNG bảng màu 8 bit (tối đa 256 màu) cho màn hình band.
 * Bản đồ chủ yếu là mảng màu phẳng nên giữ 256 màu thường gặp nhất là đủ; màu viền khử răng cưa
 * được thay bằng màu gần nhất. Ảnh nhỏ hơn PNG 32 bit khoảng 2–3 lần.
 */
object PngIndexed {
    /** @param px điểm ảnh ARGB, ảnh coi như không trong suốt. */
    fun encode(px: IntArray, w: Int, h: Int): ByteArray {
        // Đếm màu
        val counts = HashMap<Int, Int>(4096)
        for (p in px) {
            val c = p or (0xFF shl 24)
            counts[c] = (counts[c] ?: 0) + 1
        }
        val palette = counts.entries.sortedByDescending { it.value }.take(256).map { it.key }.toIntArray()
        val index = HashMap<Int, Int>(counts.size * 2)
        for (i in palette.indices) index[palette[i]] = i
        fun nearest(c: Int): Int {
            val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
            var best = 0
            var bestD = Int.MAX_VALUE
            for (i in palette.indices) {
                val p = palette[i]
                val dr = r - ((p shr 16) and 255); val dg = g - ((p shr 8) and 255); val db = b - (p and 255)
                val d = dr * dr * 3 + dg * dg * 4 + db * db * 2
                if (d < bestD) { bestD = d; best = i }
            }
            return best
        }
        // Dữ liệu ảnh: mỗi dòng 1 byte bộ lọc (0) + chỉ số màu
        val raw = ByteArray((w + 1) * h)
        var o = 0
        for (y in 0 until h) {
            raw[o++] = 0
            for (x in 0 until w) {
                val c = px[y * w + x] or (0xFF shl 24)
                val i = index[c] ?: nearest(c).also { index[c] = it }
                raw[o++] = i.toByte()
            }
        }
        val def = Deflater(9)
        def.setInput(raw); def.finish()
        val z = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        while (!def.finished()) { val n = def.deflate(buf); z.write(buf, 0, n) }
        def.end()

        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10))
        val ihdr = ByteArrayOutputStream().also {
            DataOutputStream(it).apply { writeInt(w); writeInt(h); writeByte(8); writeByte(3); writeByte(0); writeByte(0); writeByte(0) }
        }.toByteArray()
        chunk(out, "IHDR", ihdr)
        val plte = ByteArray(palette.size * 3)
        for (i in palette.indices) {
            plte[i * 3] = (palette[i] shr 16).toByte(); plte[i * 3 + 1] = (palette[i] shr 8).toByte(); plte[i * 3 + 2] = palette[i].toByte()
        }
        chunk(out, "PLTE", plte)
        chunk(out, "IDAT", z.toByteArray())
        chunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun chunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val d = DataOutputStream(out)
        d.writeInt(data.size)
        val t = type.toByteArray(Charsets.US_ASCII)
        d.write(t); d.write(data)
        val crc = CRC32(); crc.update(t); crc.update(data)
        d.writeInt(crc.value.toInt())
    }
}
