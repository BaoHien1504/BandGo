package com.jun.bandnav.band

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

/**
 * Tìm auth key của band trong log Mi Fitness (file .zip xuất từ app, hoặc từng file .log).
 * Khóa là chuỗi 32 ký tự hex đứng sau encryptKey / token / authKey.
 */
object KeyExtractor {

    data class Candidate(
        val key: String,
        val deviceName: String?,
        val model: String?,
        val count: Int,
        val lastSeen: String?, // thời điểm trong log, "2026-12-18 15:35:59"
    )

    private val keyRe = Regex("""(encryptKey|authKey|huamiAuthKey|token)["':=\s]+([0-9a-fA-F]{32})(?![0-9a-fA-F])""")
    private val nameRe = Regex(""""(?:productName|name)"\s*:\s*"([^"]{2,60})"""")
    private val modelRe = Regex(""""model"\s*:\s*"([a-z0-9._]{3,40})"""")
    private val timeRe = Regex("""^(\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2})""")

    private const val MAX_ENTRY_BYTES = 60L * 1024 * 1024

    /** Đọc một file .zip hoặc file văn bản. [isZip] = null thì tự đoán theo 2 byte đầu. */
    fun extract(input: InputStream, isZip: Boolean? = null): List<Candidate> {
        val buffered = input.buffered()
        val zip = isZip ?: run {
            buffered.mark(4)
            val a = buffered.read(); val b = buffered.read()
            buffered.reset()
            a == 'P'.code && b == 'K'.code
        }
        val acc = LinkedHashMap<String, MutableCand>()
        if (zip) {
            val zin = ZipInputStream(buffered)
            while (true) {
                val entry = zin.nextEntry ?: break
                if (!entry.isDirectory && entry.size <= MAX_ENTRY_BYTES) scanText(Limited(zin), acc)
                zin.closeEntry()
            }
        } else {
            scanText(Limited(buffered), acc)
        }
        return acc.values
            .map { Candidate(it.key, it.name, it.model, it.count, it.lastSeen) }
            .sortedWith(compareByDescending<Candidate> { it.lastSeen ?: "" }.thenByDescending { it.count })
    }

    /** Chỉ cho đọc tối đa [MAX_ENTRY_BYTES]: cỡ ghi trong file zip có thể thiếu hoặc sai. */
    private class Limited(private val src: InputStream) : InputStream() {
        private var left = MAX_ENTRY_BYTES
        override fun read(): Int = if (left <= 0) -1 else src.read().also { if (it >= 0) left-- }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = src.read(b, off, minOf(len.toLong(), left).toInt())
            if (n > 0) left -= n
            return n
        }
    }

    /** Đọc một dòng, dài quá [MAX_LINE] thì trả về từng khúc (file lạ không xuống dòng). */
    private fun nextLine(r: BufferedReader): String? {
        val sb = StringBuilder()
        while (true) {
            val c = r.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString()
            if (c != '\r'.code) sb.append(c.toChar())
            if (sb.length >= MAX_LINE) return sb.toString()
        }
    }
    private const val MAX_LINE = 4 * 1024 * 1024

    private class MutableCand(val key: String) {
        var name: String? = null
        var model: String? = null
        var count = 0
        var lastSeen: String? = null
    }

    private fun scanText(input: InputStream, acc: MutableMap<String, MutableCand>) {
        // Không đóng reader: với zip, đóng sẽ đóng luôn cả file.
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
        while (true) {
            val line = nextLine(reader) ?: break
            if (line.length < 40) continue
            if (!line.contains("Key") && !line.contains("token")) continue
            val matches = keyRe.findAll(line).toList()
            if (matches.isEmpty()) continue
            val time = timeRe.find(line)?.groupValues?.get(1)
            for (m in matches) {
                val key = m.groupValues[2].lowercase()
                if (key.all { it == '0' }) continue
                val c = acc.getOrPut(key) { MutableCand(key) }
                c.count++
                if (time != null && (c.lastSeen == null || time > c.lastSeen!!)) c.lastSeen = time
                // Tên/model gần khóa nhất trong cùng dòng (đoạn JSON của thiết bị)
                val from = maxOf(0, m.range.first - 1500)
                val to = minOf(line.length, m.range.last + 2500)
                val around = line.substring(from, to)
                if (c.name == null) c.name = nameRe.find(around)?.groupValues?.get(1)?.trim()?.ifBlank { null }
                if (c.model == null) c.model = modelRe.find(around)?.groupValues?.get(1)
            }
        }
    }
}
