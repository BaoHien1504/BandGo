package com.jun.bandnav

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jun.bandnav.band.BandLink
import com.jun.bandnav.band.KeyExtractor

/** Đọc khóa band từ file log Mi Fitness, dùng chung cho Trình cài đặt và Cài đặt. Nhiều khóa thì tự thử với band. */
internal class KeyPick(private val a: MainActivity) {
    var busy by mutableStateOf(false)
        private set
    var msg by mutableStateOf<String?>(null)
    var found by mutableStateOf(false)
        private set
    var list by mutableStateOf<List<KeyExtractor.Candidate>>(emptyList())
        private set
    /** Những khóa band đã từ chối. */
    var wrong by mutableStateOf<Set<String>>(emptySet())
        private set

    fun clear() { msg = null; found = false; list = emptyList() }

    fun read(uri: Uri, onKey: (String) -> Unit) {
        if (busy) return
        busy = true; found = false; msg = "Đang đọc file log…"; list = emptyList(); wrong = emptySet()
        val p = a.prefs
        Thread {
            val all = try {
                a.contentResolver.openInputStream(uri)?.use { KeyExtractor.extract(it, null, p.deviceMac, p.bandName) }
                    ?: throw IllegalStateException("Không mở được file")
            } catch (e: Exception) {
                a.runOnUiThread { busy = false; msg = "Lỗi đọc file: ${e.message}" }
                return@Thread
            }
            a.runOnUiThread {
                when {
                    all.isEmpty() -> { busy = false; msg = "Không thấy khóa trong file này. Tắt rồi bật Bluetooth để band kết nối lại với Mi Fitness, sau đó lấy file log lần nữa." }
                    all.size == 1 -> {
                        busy = false; found = true
                        msg = "Đã tìm thấy khóa" + (all[0].deviceName?.let { " của $it" } ?: "")
                        p.log("✓ Tìm thấy auth key trong log Mi Fitness (${all[0].deviceName ?: "?"})")
                        onKey(all[0].key)
                    }
                    p.deviceMac.isBlank() -> { busy = false; list = all; msg = "Có ${all.size} khóa, chọn khóa của band:" }
                    else -> tryAll(all, onKey)
                }
            }
        }.start()
    }

    private fun tryAll(all: List<KeyExtractor.Candidate>, onKey: (String) -> Unit) {
        val some = all.take(MAX)
        val p = a.prefs
        p.log("── Thử khóa band ──")
        BandLink.tryKeys(
            a.applicationContext, p.deviceMac, some.map { it.key }, log = { p.log(it) },
            progress = { i -> a.runOnUiThread { msg = "File có ${all.size} khóa, đang thử với band: ${i + 1}/${some.size}" } },
        ) { r ->
            a.runOnUiThread {
                busy = false
                when {
                    r is BandLink.Result.Error -> { list = all; msg = "Chưa thử được với band (${r.message.trimEnd('.')}). Bạn có thể tự chọn khóa:" }
                    r is BandLink.Result.Ok && r.value >= 0 -> {
                        found = true; msg = "Đã tìm được khóa đúng của band"
                        onKey(some[r.value].key)
                    }
                    else -> {
                        wrong = some.map { it.key }.toSet(); list = all
                        msg = "Không khóa nào trong file mở được band này. Lấy file log mới từ Mi Fitness, hoặc xem lại band đang chọn."
                    }
                }
            }
        }
    }

    companion object {
        private const val MAX = 8

        fun detail(c: KeyExtractor.Candidate, wrong: Boolean) =
            "••••" + c.key.takeLast(4) + (if (wrong) " · không đúng" else " · gặp ${c.count} lần") + (c.lastSeen?.let { " · $it" } ?: "")
    }
}
