package com.jun.bandnav

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Gọi REST API của Goong. Dùng bản V2 (địa giới hành chính sau sáp nhập 2025).
 * Chỉ quay về V1 khi V2 không tồn tại / lỗi máy chủ / trả về dữ liệu lạ;
 * lỗi khóa, hết tiền, quá giới hạn thì không gọi lại V1 (tránh tốn thêm request).
 */
object GoongApi {
    private const val HOST = "https://rsapi.goong.io"

    /** Lỗi HTTP có mã, để biết có nên thử lại V1 hay không. */
    class HttpError(val code: Int, msg: String) : IllegalStateException(msg)

    /** Lần gọi gần nhất dùng bản nào ("V2" / "V1"). */
    @Volatile var lastVersion = "V2"; private set

    /**
     * @param v2 đường dẫn V2, ví dụ "/v2/direction"
     * @param v1 đường dẫn V1 tương ứng, ví dụ "/Direction"
     * @param params tham số (chưa gồm api_key)
     * @param valid kiểm tra JSON trả về có dùng được không
     */
    fun get(v2: String, v1: String, params: Map<String, String>, key: String, log: ((String) -> Unit)? = null, valid: (JSONObject) -> Boolean): JSONObject {
        val q = (params + ("api_key" to key)).entries.joinToString("&") { "${it.key}=${enc(it.value)}" }
        try {
            val body = http("$HOST$v2?$q")
            GoongCall.of(v2, params)?.let { GoongUsage.count(it) }
            val j = JSONObject(body)
            if (valid(j)) { lastVersion = "V2"; return j }
            // V2 trả lời nhưng báo lỗi rõ ràng (không có kết quả, sai khóa…): không thử V1
            val msg = j.optString("error_message").ifBlank { j.optString("message") }
            val status = j.optString("status")
            if (status.isNotBlank() && status != "OK") throw IllegalStateException(msg.ifBlank { status })
            log?.invoke("Goong V2 trả về dữ liệu lạ, thử V1")
        } catch (e: HttpError) {
            if (e.code in listOf(400, 401, 402, 403, 429)) throw e
            log?.invoke("Goong V2 lỗi (${e.message}), thử V1")
        } catch (e: org.json.JSONException) {
            log?.invoke("Goong V2 trả về dữ liệu lạ, thử V1")
        }
        val body = http("$HOST$v1?$q")
        GoongCall.of(v2, params)?.let { GoongUsage.count(it) }
        val j = JSONObject(body)
        lastVersion = "V1"
        return j
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun http(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 15000
        c.setRequestProperty("User-Agent", Net.AGENT)
        try {
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.let { Net.text(it) }.orEmpty()
            if (code !in 200..299) {
                val msg = try {
                    val j = JSONObject(body)
                    j.optJSONObject("error")?.optString("message")?.ifBlank { null } ?: j.optString("message").ifBlank { null }
                        ?: j.optString("error_message").ifBlank { null }
                } catch (e: Exception) { null }
                throw HttpError(code, "HTTP $code" + (msg?.let { ": $it" } ?: ""))
            }
            return body
        } finally {
            c.disconnect()
        }
    }
}
