package com.jun.bandnav.band

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Đóng gói mặt đồng hồ dạng "5A A5 34 12" cho Band 9 / 9 Pro / 10 / 11 (Vela).
 *
 * Viết lại bằng Kotlin theo đặc tả và mã nguồn mở của vela-band-facekit
 * (https://github.com/aadct/vela-band-facekit, giấy phép MIT, © 2026 aadct).
 *
 * Bố cục: header 0xA8 byte → 1 face header 0x58 byte → các bảng Sec[0..9] (mỗi dòng 16 byte)
 * → dữ liệu (file Lua/PNG, phần tử hiển thị) → ảnh xem trước (RGB565+alpha nén RLE).
 * Ở đây chỉ dùng 1 kiểu mặt, 1 phần tử gốc là script lua/main.lua.
 */
object FacePacker {
    private const val MAGIC = 0x1234A55A
    private const val HEADER_SIZE = 0xA8
    private const val FACE_HEADER_SIZE = 0x58
    private const val HEADER_FLAG_10 = 0x00000800
    private const val IMAGE_FORMAT_RLE_565A = 0x00000406
    private val RLE_MAGIC = byteArrayOf(0xE0.toByte(), 0x21, 0xA5.toByte(), 0x5A)

    private fun align4(n: Int) = (n + 3) and 3.inv()
    private fun le(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    /** Mã hóa ảnh ARGB (Android Bitmap.getPixels) thành khối ảnh 0x406 RGB565+alpha RLE. */
    fun encodeRle(argb: IntArray, w: Int, h: Int): ByteArray {
        val n = w * h
        val px = IntArray(n) // 0x00AAHHLL: lo, hi, alpha
        for (i in 0 until n) {
            val c = argb[i]
            val a = (c ushr 24) and 0xFF
            var r = (c ushr 16) and 0xFF
            var g = (c ushr 8) and 0xFF
            var b = c and 0xFF
            if (a == 0) { r = 0; g = 0; b = 0 }
            val v = ((r shr 3) shl 11) or ((g shr 2) shl 5) or (b shr 3)
            px[i] = (v and 0xFF) or (((v shr 8) and 0xFF) shl 8) or (a shl 16)
        }
        val out = ByteArrayOutputStream(n)
        out.write(RLE_MAGIC)
        out.write(le(4).putInt(((w * h * 3) shl 4) or 3).array())
        fun put(p: Int) { out.write(p and 0xFF); out.write((p shr 8) and 0xFF); out.write((p shr 16) and 0xFF) }
        var i = 0
        while (i < n) {
            var run = 1
            while (i + run < n && run < 127 && px[i + run] == px[i]) run++
            if (run >= 2) {
                out.write(run); put(px[i]); i += run
            } else {
                val start = i
                var len = 0
                while (i < n && len < 127) {
                    if (i + 1 < n && px[i] == px[i + 1] && len > 0) break
                    i++; len++
                }
                out.write(0x80 or len)
                for (j in start until start + len) put(px[j])
            }
        }
        val rle = out.toByteArray()
        return le(12).putInt(IMAGE_FORMAT_RLE_565A).putInt(w or (h shl 16)).putInt(rle.size).array() + rle
    }

    /**
     * @param faceId mã mặt đồng hồ (chuỗi số, duy nhất trên band)
     * @param files các file đặt trong mặt, ví dụ "lua/main.lua", "lua/turn.png"
     * @param preview khối ảnh xem trước từ [encodeRle] (Band 9 Pro: 230×328)
     */
    fun pack(faceId: String, title: String, files: List<Pair<String, ByteArray>>, preview: ByteArray, mainScript: String = "lua/main.lua"): ByteArray {
        val sorted = files.sortedBy { it.first }
        val mainIdx = sorted.indexOfFirst { it.first == mainScript }
        require(mainIdx >= 0) { "Thiếu $mainScript" }

        val cnt0 = 1
        val cnt5 = sorted.size
        val off0 = HEADER_SIZE + FACE_HEADER_SIZE
        val off1 = off0 + cnt0 * 16
        val off2 = off1
        val off3 = off2
        val off4 = off3
        val off5 = off4
        val off6 = off5 + cnt5 * 16
        val off7 = off6
        val off8 = off7
        val off9 = off8
        val tblEnd = off9
        val offsetData = align4(tblEnd)

        val payloads = ByteArrayOutputStream()
        repeat(offsetData - tblEnd) { payloads.write(0) }

        // Sec[5]: file
        val fileLocs = ArrayList<Pair<Int, Int>>()
        for ((name, data) in sorted) {
            val nb = name.toByteArray(Charsets.US_ASCII)
            require(nb.size < 256 && data.size < 0xFFFFFF) { "File $name quá lớn" }
            val entry = le(4).putInt((nb.size shl 24) or data.size).array() + ByteArray(16) + nb + data
            val off = offsetData + payloads.size()
            payloads.write(entry)
            repeat((-entry.size) and 3) { payloads.write(0) }
            fileLocs.add(off to entry.size)
        }

        // Sec[0]: phần tử gốc = script chính tại (0,0)
        val elemOff = offsetData + payloads.size()
        payloads.write(le(16).putInt(0x05000000 or mainIdx).putShort(0).putShort(0).putInt(0).putInt(0).array())

        val tables = ByteArrayOutputStream()
        tables.write(le(16).putInt(0).putInt(0).putInt(elemOff).putInt(16).array())
        fileLocs.forEachIndexed { i, (off, size) ->
            tables.write(le(16).putInt(0x05000000 or i).putInt(0).putInt(off).putInt(size).array())
        }

        val previewOffset = offsetData + payloads.size()
        payloads.write(preview)
        repeat((-preview.size) and 3) { payloads.write(0) }

        val hdr = le(HEADER_SIZE)
        hdr.putInt(0x00, MAGIC)
        hdr.putInt(0x10, HEADER_FLAG_10)
        hdr.put(0x1C, 1)
        hdr.put(0x1E, 0)
        hdr.putInt(0x20, previewOffset)
        faceId.toByteArray(Charsets.US_ASCII).take(63).forEachIndexed { i, b -> hdr.put(0x28 + i, b) }
        truncateUtf8(title, 63).forEachIndexed { i, b -> hdr.put(0x68 + i, b) }

        val fh = le(FACE_HEADER_SIZE)
        fh.putInt(0x00, 0)
        fh.putInt(0x04, previewOffset)
        val counts = intArrayOf(cnt0, 0, 0, 0, 0, cnt5, 0, 0, 0, 0)
        val offs = intArrayOf(off0, off1, off2, off3, off4, off5, off6, off7, off8, off9)
        for (s in 0 until 10) {
            fh.putInt(8 + s * 8, counts[s])
            fh.putInt(12 + s * 8, offs[s])
        }

        val head = hdr.array() + fh.array() + tables.toByteArray()
        check(head.size == tblEnd) { "Sai kích thước bảng" }
        return head + payloads.toByteArray()
    }

    private fun truncateUtf8(s: String, max: Int): ByteArray {
        var b = s.toByteArray(Charsets.UTF_8)
        var t = s
        while (b.size > max && t.isNotEmpty()) { t = t.dropLast(1); b = t.toByteArray(Charsets.UTF_8) }
        return b
    }

    /** Mã mặt đồng hồ ghi trong file (0x28). */
    fun faceIdOf(face: ByteArray): String =
        String(face, 0x28, 64, Charsets.US_ASCII).substringBefore('\u0000')
}
