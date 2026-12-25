package com.jun.bandnav

import org.json.JSONObject

/** Bản phát hành mới trên GitHub. */
data class NewVersion(val version: String, val notes: List<String>, val mb: Double, val url: String)

/**
 * Báo có bản mới: hỏi GitHub khi mở app, tối đa mỗi ngày một lần. App không tự tải hay tự cài,
 * chỉ mở trình duyệt tới file APK trên trang phát hành chính thức.
 */
object Updates {
    private const val API = "https://api.github.com/repos/BaoHien1504/BandGo/releases/latest"
    private const val DAY = 24 * 3600_000L
    private const val RETRY = 3600_000L
    private val VERSION = Regex("""\d{1,4}(\.\d{1,4}){1,3}""")

    /** [a] mới hơn [b]? So từng số: 2.10.0 mới hơn 2.9.9. */
    fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrNull(i) ?: 0) - (y.getOrNull(i) ?: 0)
            if (d != 0) return d > 0
        }
        return false
    }

    /** Lấy các gạch đầu dòng trong nội dung bản phát hành, bỏ ký hiệu Markdown. */
    fun notes(body: String): List<String> = body.lines().map { it.trim() }
        .filter { it.startsWith("- ") || it.startsWith("* ") }
        .map { it.drop(2).replace(Regex("""\[([^\]]*)]\([^)]*\)"""), "$1").replace("**", "").replace("`", "").trim() }
        .filter { it.isNotEmpty() }.map { if (it.length > 160) it.take(157) + "…" else it }.take(6)

    /** Đọc trả lời của GitHub. Chưa gắn file APK, hoặc link lạ thì coi như chưa có bản mới. */
    fun parse(json: String): NewVersion? {
        val o = JSONObject(json)
        if (o.optBoolean("draft") || o.optBoolean("prerelease")) return null
        val v = o.optString("tag_name").removePrefix("v")
        if (!VERSION.matches(v)) return null
        val files = o.optJSONArray("assets") ?: return null
        for (i in 0 until files.length()) {
            val f = files.getJSONObject(i)
            val url = f.optString("browser_download_url")
            if (!f.optString("name").endsWith(".apk") || !url.startsWith("${Net.SOURCE_URL}/releases/download/")) continue
            return NewVersion(v, notes(o.optString("body")), f.optLong("size") / 1048576.0, url)
        }
        return null
    }

    /** Đã tới lúc hỏi lại chưa? Lần trước lỗi thì chờ 1 giờ, xong thì chờ 1 ngày. Đồng hồ máy bị chỉnh lùi thì hỏi luôn. */
    fun due(now: Long, at: Long, ok: Boolean): Boolean = now < at || now - at >= if (ok) DAY else RETRY

    /** Bản mới hơn bản đang dùng, theo lần hỏi gần nhất; kể cả khi đã ẩn hoặc tắt báo. */
    fun saved(prefs: Prefs, current: String): NewVersion? =
        try { prefs.updateJson.takeIf { it.isNotEmpty() }?.let { parse(it) } } catch (e: Exception) { null }?.takeIf { newer(it.version, current) }

    /** Bản cần báo lúc này, hoặc null: đang tắt, đã cài rồi, đã bấm ✕, hoặc vừa bấm "Để sau". */
    fun toShow(prefs: Prefs, current: String): NewVersion? {
        if (!prefs.updateOn) return null
        val n = saved(prefs, current) ?: return null
        if (prefs.updateHidden == n.version) return null
        val wait = prefs.updateLater - System.currentTimeMillis()
        return n.takeUnless { wait in 1..DAY }
    }

    fun later(prefs: Prefs) { prefs.updateLater = System.currentTimeMillis() + DAY }

    /** Gọi ngoài luồng chính. @return true nếu vừa hỏi xong. */
    @Synchronized fun check(prefs: Prefs): Boolean {
        val now = System.currentTimeMillis()
        if (!prefs.updateOn || !due(now, prefs.updateAt, prefs.updateOk)) return false
        return ask(prefs, "") == Answer.NEW
    }

    /** Kết quả một lần hỏi. PENDING: có bản mới nhưng trang phát hành chưa gắn xong file APK. */
    enum class Answer { NEW, LATEST, PENDING, FAILED }

    /** Hỏi GitHub ngay, không cần đủ một ngày (nút "Kiểm tra ngay"). Gọi ngoài luồng chính. */
    @Synchronized fun ask(prefs: Prefs, current: String, fetch: () -> String? = ::latest): Answer {
        prefs.updateOk = false; prefs.updateAt = System.currentTimeMillis()
        return try {
            val body = fetch() ?: return Answer.FAILED
            // Vừa tạo bản phát hành, file APK chưa gắn xong: lát hỏi lại
            val n = parse(body)
            if (n == null) {
                val v = JSONObject(body).optString("tag_name").removePrefix("v")
                if (!VERSION.matches(v)) return Answer.FAILED
                if (newer(v, current)) return Answer.PENDING
                prefs.updateOk = true
                return Answer.LATEST
            }
            prefs.updateJson = body; prefs.updateOk = true
            if (newer(n.version, current)) Answer.NEW else Answer.LATEST
        } catch (e: Exception) { Answer.FAILED } // Không có mạng, GitHub không trả lời
    }

    private fun latest(): String? {
        val c = java.net.URL(API).openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 10000
        c.setRequestProperty("User-Agent", Net.AGENT)
        c.setRequestProperty("Accept", "application/vnd.github+json")
        return try {
            if (c.responseCode != 200) null else Net.read(c.inputStream, 512 * 1024).toString(Charsets.UTF_8)
        } finally { c.disconnect() }
    }

    /** "Lần cuối: hôm nay, 9:30". */
    fun lastText(at: Long, ok: Boolean, now: Long = System.currentTimeMillis()): String {
        if (at <= 0) return "Chưa kiểm tra lần nào"
        if (!ok) return "Lần trước chưa hỏi được"
        val zone = java.time.ZoneId.systemDefault()
        val t = java.time.Instant.ofEpochMilli(at).atZone(zone)
        val time = "%d:%02d".format(java.util.Locale.ROOT, t.hour, t.minute)
        return when (java.time.temporal.ChronoUnit.DAYS.between(t.toLocalDate(), java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate())) {
            0L -> "Lần cuối: hôm nay, $time"
            1L -> "Lần cuối: hôm qua, $time"
            else -> "Lần cuối: ${t.dayOfMonth}/${t.monthValue}, $time"
        }
    }
}
