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
        val matches: Boolean = false, // log ghi khóa này đi cùng địa chỉ hoặc tên của band đang chọn
    )

    // Dấu \\ trước ngoặc kép: JSON nằm trong một chuỗi JSON khác
    private val keyRe = Regex("""(encryptKey|encrypt_key|authKey|huamiAuthKey|token)["'\\:=\s]+([0-9a-fA-F]{32})(?![0-9a-fA-F])""")
    private val nameRe = Regex("""\\*"(?:productName|name)\\*"\s*:\s*\\*"([^"\\]{2,60})|\b(?:productName|name)=([^,;(){}\[\]"]{2,60})""")
    private val modelRe = Regex("""\\*"model\\*"\s*:\s*\\*"([a-z0-9._]{3,40})|\bmodel=([a-z0-9._]{3,40})""")
    private val macRe = Regex("""(?<![0-9A-Fa-f:])[0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5}(?![0-9A-Fa-f:])""")
    private val timeRe = Regex("""^(\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2})""")

    private const val MAX_ENTRY_BYTES = 60L * 1024 * 1024

    /**
     * Đọc một file .zip hoặc file văn bản. [isZip] = null thì tự đoán theo 2 byte đầu.
     * [mac], [bandName]: band đang chọn, khóa của nó được xếp lên đầu.
     */
    fun extract(input: InputStream, isZip: Boolean? = null, mac: String = "", bandName: String = ""): List<Candidate> {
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
            .map {
                val hit = (mac.isNotBlank() && mac.uppercase() in it.macs) || (bandName.isNotBlank() && it.name.equals(bandName, true))
                it.strong to Candidate(it.key, it.name, it.model, it.count, it.lastSeen, hit)
            }
            // "token" trơ trọi có thể là mã đăng nhập không liên quan tới band: xếp sau cùng
            .sortedWith(
                compareByDescending<Pair<Boolean, Candidate>> { it.second.matches }
                    .thenByDescending { it.first || it.second.deviceName != null }
                    .thenByDescending { it.second.lastSeen ?: "" }.thenByDescending { it.second.count },
            )
            .map { it.second }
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
        var strong = false
        val macs = HashSet<String>()
    }

    private fun Regex.first(s: String): String? = find(s)?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
        // "name=X encryptKey=…" không có dấu ngăn: cắt ở trường kế tiếp, và không bao giờ để khóa lọt vào tên
        ?.replace(Regex("""\s+\w+\s*[=:].*"""), "")?.trim()?.takeIf { it.isNotEmpty() && !Regex("[0-9a-fA-F]{12,}").containsMatchIn(it) }

    /** Các khóa trong [s] không phải [key]. [strong]: chỉ kể những trường chắc chắn là khóa thiết bị. */
    private fun others(s: String, key: String, strong: Boolean): Set<String> =
        keyRe.findAll(s).filter { !strong || it.groupValues[1] != "token" }.map { it.groupValues[2].lowercase() }.filter { it != key }.toSet()

    /**
     * Đoạn mô tả đúng thiết bị giữ khóa ở [at]: đi từ khóa ra từng lớp ngoặc bao ngoài tới khi thấy tên.
     * Lớp nào có khóa của thiết bị khác thì dừng, vì tên trong đó không chắc là của khóa này.
     */
    private fun owner(line: String, at: IntRange, key: String, strong: Boolean): String? {
        var i = at.first
        var j = at.last
        var best: String? = null
        repeat(8) {
            var depth = 0
            i--
            while (i >= 0 && at.first - i < SPAN) { val c = line[i]; if (c == '}' || c == ')') depth++ else if (c == '{' || c == '(') { if (depth == 0) break; depth-- }; i-- }
            depth = 0
            j++
            while (j < line.length && j - at.last < SPAN) { val c = line[j]; if (c == '{' || c == '(') depth++ else if (c == '}' || c == ')') { if (depth == 0) break; depth-- }; j++ }
            if (i < 0 || j >= line.length || at.first - i >= SPAN || j - at.last >= SPAN) {
                // Hết ngoặc: cả dòng chỉ có một khóa thì vẫn lấy phần quanh khóa
                val around = line.substring(maxOf(0, at.first - 1500), minOf(line.length, at.last + 2500))
                return if (others(around, key, false).isEmpty()) around else best
            }
            val part = line.substring(i, j + 1)
            val near = others(part, key, true)
            if (if (strong) near.isNotEmpty() else near.size > 1 || others(part, key, false).size > 1) return best
            best = part
            if (nameRe.containsMatchIn(part)) return part
        }
        return best
    }
    private const val SPAN = 20_000

    private fun scanText(input: InputStream, acc: MutableMap<String, MutableCand>) {
        // Không đóng reader: với zip, đóng sẽ đóng luôn cả file.
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
        while (true) {
            val line = nextLine(reader) ?: break
            if (line.length < 40) continue
            if (!line.contains("Key") && !line.contains("_key") && !line.contains("token")) continue
            val matches = keyRe.findAll(line).toList()
            if (matches.isEmpty()) continue
            val time = timeRe.find(line)?.groupValues?.get(1)
            for (m in matches) {
                val key = m.groupValues[2].lowercase()
                if (key.all { it == '0' }) continue
                val c = acc.getOrPut(key) { MutableCand(key) }
                c.count++
                if (time != null && (c.lastSeen == null || time > c.lastSeen!!)) c.lastSeen = time
                val strong = m.groupValues[1] != "token"
                if (strong) c.strong = true
                if (c.name != null && c.model != null && c.macs.isNotEmpty()) continue
                val own = owner(line, m.range, key, strong) ?: continue
                if (c.name == null) c.name = nameRe.first(own)
                if (c.model == null) c.model = modelRe.first(own)
                macRe.findAll(own).forEach { c.macs += it.value.uppercase() }
            }
        }
    }
}
