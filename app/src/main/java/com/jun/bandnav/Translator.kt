package com.jun.bandnav

/**
 * Dịch câu tiếng Việt sang ngôn ngữ khác theo bảng "câu gốc ⇥ bản dịch".
 *
 * Trong câu gốc: {} là phần thay đổi (tên đường, số…), {#} là số, {m} là tên một kiểu rẽ, {M} cũng vậy nhưng viết hoa hết. Bản dịch gọi lại bằng {0}, {1}…
 * Câu ghép bằng " · ", xuống dòng hoặc nhiều câu liền nhau thì dịch từng phần. Phần không có trong bảng (tên đường, địa điểm) giữ nguyên.
 * App luôn chạy bằng câu tiếng Việt, chỉ dịch lúc hiện ra, nên không được so sánh chữ đã dịch.
 */
class Translator(lines: List<String>) {
    private class Pattern(val vi: String, val en: String, val need: String, val weight: Int, val re: Regex)

    private val exact = HashMap<String, String>()
    private val folded = HashMap<String, Pair<String, String>>()
    private val patterns: List<Pattern>
    private val cache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>?) = size > 3000
    }

    init {
        val ps = ArrayList<Pattern>()
        for (l in lines) {
            val i = l.indexOf('\t')
            if (i <= 0) continue
            val vi = l.substring(0, i); val en = l.substring(i + 1)
            if (!HOLE.containsMatchIn(vi)) {
                exact[vi] = en
                // "RẼ TRÁI" viết thường thành "Rẽ trái" thì bản dịch cũng vậy
                folded.getOrPut(vi.lowercase()) { if (vi == vi.uppercase() && en == en.uppercase()) sentence(vi) to sentence(en) else vi to en }
                continue
            }
            val parts = HOLE.split(vi)
            val holes = HOLE.findAll(vi).map { it.value }.toList()
            val re = StringBuilder("^")
            parts.forEachIndexed { k, p ->
                re.append(Regex.escape(p))
                if (k < holes.size) re.append(when (holes[k]) { "{#}" -> """(\d[\d.,]*)"""; "{m}" -> "($MANEUVERS)"; "{M}" -> "(?-i:(${MANEUVERS.uppercase()}))"; else -> """([\s\S]+?)""" })
            }
            ps += Pattern(vi, en, parts.maxByOrNull { it.length }!!.trim().lowercase(), parts.sumOf { it.length } + if (holes.any { it == "{m}" || it == "{M}" }) 40 else 0, Regex(re.append("$").toString(), RegexOption.IGNORE_CASE))
        }
        patterns = ps.sortedByDescending { it.weight }
    }

    fun t(s: String): String {
        if (s.isBlank()) return s
        synchronized(cache) { cache[s]?.let { return it } }
        val r = DECIMAL.replace(tr(s, 0), "$1.$2")
        synchronized(cache) { cache[s] = r }
        return r
    }

    private fun tr(s: String, depth: Int): String {
        val core = s.trim()
        if (core.isEmpty() || depth > 6) return s
        val r = core(core, depth) ?: return s
        val a = s.indexOf(core)
        return s.substring(0, a) + r + s.substring(a + core.length)
    }

    /** null = không có gì để dịch. */
    private fun core(s: String, depth: Int): String? {
        exact[s]?.let { return it }
        folded[s.lowercase()]?.let { (vi, en) -> return style(s, vi, en) }
        if ('\n' in s) return s.split("\n").joinToString("\n") { tr(it, depth + 1) }
        val low = s.lowercase()
        if (DOT in s) return match(s, low, true, depth) ?: s.split(DOT).joinToString(DOT) { tr(it, depth + 1) }
        match(s, low, false, depth)?.let { return it }
        val parts = SENTENCE.split(s)
        if (parts.size > 1) return parts.joinToString(" ") { tr(it, depth + 1) }
        // "tìm đường 5, gợi ý địa điểm 3": chỉ tách khi mọi phần đều dịch được, để không đụng tới địa chỉ
        val list = s.split(", ").takeIf { it.size > 1 }?.map { core(it, depth + 1) ?: return null } ?: return null
        return list.joinToString(", ")
    }

    private fun match(s: String, low: String, dot: Boolean, depth: Int): String? {
        for (p in patterns) {
            if ((DOT in p.vi) != dot || p.need !in low) continue
            val g = p.re.find(s)?.groupValues ?: continue
            val en = SLOT.replace(p.en) { m -> tr(g[m.groupValues[1].toInt() + 1], depth + 1) }
            return if (p.vi[0] == '{') en else style(s, p.vi, en)
        }
        return null
    }

    private fun sentence(s: String) = s.lowercase().replaceFirstChar { it.uppercase() }

    /** Câu gốc viết hoa hay thường chữ đầu khác với trong bảng thì bản dịch theo như vậy. */
    private fun style(s: String, vi: String, en: String): String = when {
        en.isEmpty() || s[0] == vi[0] -> en
        s[0].isUpperCase() -> en.replaceFirstChar { it.uppercase() }
        en.length > 1 && en[1].isUpperCase() -> en
        else -> en.replaceFirstChar { it.lowercase() }
    }

    private companion object {
        const val DOT = " · "
        val HOLE = Regex("""\{[#mM]?\}""")
        val SLOT = Regex("""\{(\d+)\}""")
        val SENTENCE = Regex("""(?<=[.!?:]) (?=\p{Lu})""")
        /** Số lẻ kiểu Việt "6,4" → "6.4". */
        val DECIMAL = Regex("""(?<![\d.,])(\d+),(\d)(?!\d)""")
        const val MANEUVERS = "rẽ trái|rẽ phải|chếch trái|chếch phải|quẹo gắt trái|quẹo gắt phải|quay đầu|vòng xoay|đi thẳng|đến nơi|giữ bên trái|giữ bên phải|nhập làn|lối ra trái|lối ra phải|lên phà|tiếp tục|đi tiếp"
    }
}
