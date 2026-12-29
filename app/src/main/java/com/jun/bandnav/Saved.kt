package com.jun.bandnav

import org.json.JSONArray
import org.json.JSONObject

/**
 * Một nơi người dùng tự lưu. [name] là tên họ đặt, [from] là tên gốc lúc tìm thấy.
 * [kind]: [Saved.HOME], [Saved.WORK] hoặc [Saved.OTHER].
 */
data class SavedPlace(val kind: String, val name: String, val from: String, val address: String, val pos: LatLon) {
    /** Để mở màn Xem trước lộ trình. Địa chỉ kèm tên gốc khi đã đặt tên khác. */
    fun toPlace(): Place {
        val known = fold(name) == fold(from) || from.isBlank() || fold(address).contains(fold(from))
        return Place(name, if (known) address else listOf(from, address).filter { it.isNotBlank() }.joinToString(", "), pos)
    }

    /** Dòng nhỏ dưới tên: đặt tên khác thì ghi cả tên gốc. */
    fun sub(near: Boolean): String {
        val s = PlaceLabel.sub(Place(from, address, pos), near)
        val t = PlaceLabel.title(from)
        return if (fold(t) == fold(name)) s else listOf(t, s).filter { it.isNotBlank() }.joinToString(", ")
    }
}

/** Nơi đã lưu: Nhà, Công ty đứng đầu, rồi tới nơi mới lưu. Chỉ nằm trong máy. */
object Saved {
    const val HOME = "home"
    const val WORK = "work"
    const val OTHER = ""
    const val MAX = 100

    fun read(raw: String): List<SavedPlace> = try {
        val a = JSONArray(raw)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            SavedPlace(o.optString("k"), o.getString("n"), o.optString("f"), o.optString("a"), LatLon(o.getDouble("lat"), o.getDouble("lon")))
        }
    } catch (e: Exception) { emptyList() }

    fun write(list: List<SavedPlace>): String {
        val a = JSONArray()
        for (x in list) a.put(JSONObject().put("k", x.kind).put("n", x.name).put("f", x.from).put("a", x.address).put("lat", x.pos.lat).put("lon", x.pos.lon))
        return a.toString()
    }

    /** Thêm hoặc sửa. [old] là bản cũ của chính nơi này. Mỗi máy chỉ có một Nhà và một Công ty. */
    fun put(list: List<SavedPlace>, p: SavedPlace, old: SavedPlace?): List<SavedPlace> {
        val rest = list.filter { it != old && it != p && (p.kind == OTHER || it.kind != p.kind) }
        return sort(listOf(p) + rest).take(MAX)
    }

    fun sort(list: List<SavedPlace>) = list.sortedBy { when (it.kind) { HOME -> 0; WORK -> 1; else -> 2 } }

    /** Nơi này đã lưu chưa: cùng tên ở sát nhau, hoặc đúng tọa độ đó. Hai quán cạnh nhau vẫn là hai nơi. */
    fun find(list: List<SavedPlace>, p: Place): SavedPlace? {
        val pos = p.pos ?: return null
        val n = fold(p.name)
        return list.firstOrNull { Geo.distance(it.pos, pos) < 50 && (fold(it.name) == n || fold(it.from) == n) }
            ?: list.firstOrNull { Geo.distance(it.pos, pos) < 3 }
    }

    /** Đang mở bằng tên tự đặt ("Nhà"): không ghi thêm vào "Gần đây". */
    fun isLabel(list: List<SavedPlace>, p: Place): Boolean =
        find(list, p)?.let { it.name == p.name && fold(it.name) != fold(it.from) } ?: false
}
