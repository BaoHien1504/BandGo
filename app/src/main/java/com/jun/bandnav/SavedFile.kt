package com.jun.bandnav

import org.json.JSONArray
import org.json.JSONObject

/**
 * File xuất / nhập nơi đã lưu: JSON, chỉ có nơi đã lưu, không có khóa hay nhật ký.
 * Đổi cấu trúc thì tăng [VERSION] và vẫn đọc được bản cũ.
 */
object SavedFile {
    const val TYPE = "saved-places"
    const val VERSION = 1
    /** File thật chỉ vài chục KB; lớn hơn mức này thì chắc chắn chọn nhầm. */
    const val MAX_BYTES = 1_000_000

    class BadFile(message: String) : Exception(message)

    /** @param bad số nơi bỏ qua vì thiếu tên hoặc sai tọa độ */
    class Content(val places: List<SavedPlace>, val bad: Int)

    fun write(list: List<SavedPlace>): String {
        val a = JSONArray()
        for (x in list) a.put(
            JSONObject().put("kind", x.kind.ifBlank { "other" }).put("name", x.name).put("original", x.from)
                .put("address", x.address).put("lat", x.pos.lat).put("lon", x.pos.lon),
        )
        return JSONObject().put("app", "BandGo").put("type", TYPE).put("version", VERSION).put("places", a).toString(2)
    }

    /** Ném [BadFile] nếu không phải file của BandGo. */
    fun read(text: String): Content {
        val notOurs = "Đây không phải file nơi đã lưu của BandGo"
        val o = try { JSONObject(text.trim().removePrefix("\uFEFF")) } catch (e: Exception) { throw BadFile(notOurs) }
        if (o.optString("type") != TYPE) throw BadFile(notOurs)
        if (o.optInt("version", 0) > VERSION) throw BadFile("File này của bản BandGo mới hơn, hãy cập nhật app rồi nhập lại")
        val a = o.optJSONArray("places") ?: throw BadFile(notOurs)
        val out = ArrayList<SavedPlace>()
        var bad = 0
        for (i in 0 until a.length()) {
            val p = try { place(a.getJSONObject(i)) } catch (e: Exception) { null }
            if (p == null) bad++ else out += p
        }
        return Content(out, bad)
    }

    private fun place(o: JSONObject): SavedPlace? {
        fun str(k: String, max: Int) = if (o.isNull(k)) "" else o.optString(k).replace(Regex("\\s+"), " ").trim().take(max)
        val name = str("name", 40)
        val lat = o.getDouble("lat"); val lon = o.getDouble("lon")
        // Viết kiểu "trong khoảng" để NaN cũng bị loại
        if (name.isEmpty() || !(lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180)) return null
        val kind = when (str("kind", 10)) { "home" -> Saved.HOME; "work" -> Saved.WORK; else -> Saved.OTHER }
        return SavedPlace(kind, name, str("original", 200).ifEmpty { name }, str("address", 300), LatLon(lat, lon))
    }

    /**
     * Việc sẽ làm khi nhập, để hỏi trước.
     * @param home Nhà trong file, khác Nhà đang lưu; [work] tương tự với Công ty
     * @param full số nơi không còn chỗ
     */
    class Plan(val total: Int, val add: List<SavedPlace>, val same: Int, val home: SavedPlace?, val work: SavedPlace?, val bad: Int, val full: Int) {
        fun count(takeHome: Boolean, takeWork: Boolean) = add.size + (if (takeHome && home != null) 1 else 0) + (if (takeWork && work != null) 1 else 0)
    }

    private fun same(a: SavedPlace, b: SavedPlace): Boolean {
        val d = Geo.distance(a.pos, b.pos)
        return d < 3 && fold(a.name) == fold(b.name) || d < 50 && fold(a.from) == fold(b.from)
    }

    fun plan(now: List<SavedPlace>, file: Content): Plan {
        val add = ArrayList<SavedPlace>()
        var same = 0; var full = 0
        var home: SavedPlace? = null; var work: SavedPlace? = null
        for (x in file.places) {
            val all = now + add
            val slot = if (x.kind == Saved.OTHER) null else all.firstOrNull { it.kind == x.kind }
            when {
                // Nhà / Công ty: máy đã có một nơi khác thì để người dùng chọn
                slot != null && same(slot, x) -> same++
                slot != null && slot in now -> if (x.kind == Saved.HOME && home == null) home = x else if (x.kind == Saved.WORK && work == null) work = x else same++
                slot != null -> same++
                x.kind == Saved.OTHER && all.any { same(it, x) } -> same++
                all.size >= Saved.MAX -> full++
                else -> add += x
            }
        }
        return Plan(file.places.size + file.bad, add, same, home, work, file.bad, full)
    }

    /** Nơi đang có trong máy giữ nguyên thứ tự và không mất, trừ Nhà / Công ty khi chọn thay. */
    fun apply(now: List<SavedPlace>, p: Plan, takeHome: Boolean, takeWork: Boolean): List<SavedPlace> {
        val home = p.home?.takeIf { takeHome }; val work = p.work?.takeIf { takeWork }
        val kept = now.map { if (it.kind == Saved.HOME && home != null) home else if (it.kind == Saved.WORK && work != null) work else it }
        return Saved.sort(kept + p.add)
    }
}
