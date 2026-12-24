package com.jun.bandnav

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Lấy đường từ ô bản đồ vector của OpenFreeMap (dữ liệu OpenStreetMap, định dạng OpenMapTiles, miễn phí, qua CDN).
 * Ổn định hơn nhiều so với Overpass; ô đã tải được lưu trong máy 30 ngày. Lỗi thì quay sang Overpass.
 */
object MapTiles {
    private const val Z = 14
    private const val TILEJSON = "https://tiles.openfreemap.org/planet"
    private const val CACHE_DAYS = 30L

    /** Thư mục lưu ô bản đồ (đặt từ app: context.cacheDir). */
    @Volatile var cacheDir: File? = null
    @Volatile private var tileTemplate: String? = null
    @Volatile private var templateAt = 0L

    /** Nguồn của lần tải gần nhất, để ghi nhật ký. */
    @Volatile var lastSource: String = ""

    /** Đường quanh một điểm: thử ô bản đồ trước, lỗi thì dùng Overpass. */
    fun roadsAround(center: LatLon, radiusM: Int): List<Road> {
        val tileErr = try {
            val roads = fromTiles(center, radiusM)
            lastSource = "OpenFreeMap"
            return roads
        } catch (e: Exception) {
            e.message ?: e.javaClass.simpleName
        }
        try {
            val roads = Overpass.roadsAround(center, radiusM)
            lastSource = "Overpass (ô bản đồ lỗi: $tileErr)"
            return roads
        } catch (e: Exception) {
            throw IllegalStateException("Ô bản đồ: $tileErr | Overpass: ${e.message}")
        }
    }

    /**
     * Tải sẵn các ô bản đồ phủ dọc lộ trình (cách lộ trình tối đa [marginM] mét) vào bộ nhớ máy.
     * @return (số ô đã có sẵn, số ô mới tải, số ô lỗi)
     */
    fun prefetchAlong(points: List<LatLon>, marginM: Int = 1100, maxTiles: Int = 150): Triple<Int, Int, Int> {
        val tiles = LinkedHashSet<Pair<Int, Int>>()
        var last: LatLon? = null
        for (p in points + listOfNotNull(points.lastOrNull())) {
            if (last != null && Geo.distance(last, p) < 200 && p !== points.last()) continue
            last = p
            val dLat = marginM / 111_320.0
            val dLon = marginM / (111_320.0 * cos(Math.toRadians(p.lat)).coerceAtLeast(0.1))
            for (x in tileX(p.lon - dLon)..tileX(p.lon + dLon)) for (y in tileY(p.lat + dLat)..tileY(p.lat - dLat)) tiles += x to y
            if (tiles.size >= maxTiles) break
        }
        var had = 0; var got = 0; var bad = 0
        for ((x, y) in tiles.take(maxTiles)) {
            val f = cacheDir?.let { File(it, "tiles/$Z/$x/$y.pbf") }
            if (f != null && f.exists() && System.currentTimeMillis() - f.lastModified() < CACHE_DAYS * 86_400_000L) { had++; continue }
            try { load(x, y); got++ } catch (e: Exception) { bad++ }
        }
        return Triple(had, got, bad)
    }

    /** Đường phủ dọc cả lộ trình (cho bản đồ Toàn tuyến). Chỉ dùng ô đã có / tải được, tối đa [maxTiles] ô. */
    fun roadsAlong(points: List<LatLon>, marginM: Int = 500, maxTiles: Int = 60): List<Road> {
        if (points.isEmpty()) return emptyList()
        val tiles = LinkedHashSet<Pair<Int, Int>>()
        var last: LatLon? = null
        for (p in points) {
            if (last != null && Geo.distance(last, p) < 200) continue
            last = p
            val dLat = marginM / 111_320.0
            val dLon = marginM / (111_320.0 * cos(Math.toRadians(p.lat)).coerceAtLeast(0.1))
            for (x in tileX(p.lon - dLon)..tileX(p.lon + dLon)) for (y in tileY(p.lat + dLat)..tileY(p.lat - dLat)) tiles += x to y
            if (tiles.size >= maxTiles) break
        }
        val raw = ArrayList<RawLine>()
        val names = ArrayList<RawLine>()
        for ((x, y) in tiles) try { addTile(x, y, raw, names) } catch (_: Exception) {}
        var minLa = 90.0; var maxLa = -90.0; var minLo = 180.0; var maxLo = -180.0
        for (p in points) { minLa = minOf(minLa, p.lat); maxLa = maxOf(maxLa, p.lat); minLo = minOf(minLo, p.lon); maxLo = maxOf(maxLo, p.lon) }
        val center = LatLon((minLa + maxLa) / 2, (minLo + maxLo) / 2)
        val radius = Geo.distance(center, LatLon(maxLa, maxLo)) + marginM
        return assemble(raw, names, center, radius * 1.5)
    }

    /** Đường và tên đường phủ kín một khung nhìn. [complete] = false nếu có ô không tải được. */
    class View(val roads: List<Road>, val names: List<Road>, val complete: Boolean)

    @Volatile private var viewKey = ""
    @Volatile private var viewCache: View? = null

    /**
     * Đường phủ kín khung nhìn (không chỉ dọc lộ trình). Khung rộng thì dùng ô tỉ lệ nhỏ hơn: ít ô, và ô loại này
     * chỉ còn các đường chính nên bản đồ cũng đỡ rối.
     */
    fun roadsInView(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, maxTiles: Int = 12): View {
        var z = Z
        fun count(z: Int) = (tileX(maxLon, z) - tileX(minLon, z) + 1).toLong() * (tileY(minLat, z) - tileY(maxLat, z) + 1)
        while (z > 6 && count(z) > maxTiles) z--
        val xs = tileX(minLon, z)..tileX(maxLon, z)
        val ys = tileY(maxLat, z)..tileY(minLat, z)
        val key = "$z/$xs/$ys"
        viewCache?.let { if (viewKey == key) return it }
        // Tải song song cho nhanh (thường 6–12 ô)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val jobs = xs.flatMap { x -> ys.map { y -> Triple(x, y, pool.submit(java.util.concurrent.Callable { load(x, y, z) })) } }
        val raw = ArrayList<RawLine>()
        val names = ArrayList<RawLine>()
        var bad = 0
        for ((x, y, job) in jobs) try { decode(job.get(), x, y, raw, names, z) } catch (_: Exception) { bad++ }
        pool.shutdown()
        val center = LatLon((minLat + maxLat) / 2, (minLon + maxLon) / 2)
        val roads = assemble(raw, emptyList(), center, Double.MAX_VALUE)
        // Ô tỉ lệ nhỏ: nét của lớp tên không trùng từng điểm với lớp đường, nên ghi tên theo chính nét của lớp tên
        val labels = names.mapNotNull { n -> rankOf(n.cls)?.let { Road(n.keys, n.pts, it, n.name) } }
        val v = View(roads, labels, bad == 0)
        if (bad == 0) { viewCache = v; viewKey = key }
        return v
    }

    /** Ô đã giải mã, giữ vài ô gần nhất: các lần gửi liền nhau hầu như dùng lại cùng những ô này. */
    private class Decoded(val roads: List<RawLine>, val names: List<RawLine>)
    private const val KEEP_TILES = 12
    private val decoded = object : LinkedHashMap<Long, Decoded>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, Decoded>?) = size > KEEP_TILES
    }

    private fun addTile(x: Int, y: Int, raw: MutableList<RawLine>, names: MutableList<RawLine>) {
        val key = (x.toLong() shl 32) or y.toLong()
        val d = synchronized(decoded) { decoded[key] } ?: run {
            val r = ArrayList<RawLine>(); val n = ArrayList<RawLine>()
            decode(load(x, y), x, y, r, n)
            Decoded(r, n).also { synchronized(decoded) { decoded[key] = it } }
        }
        raw += d.roads; names += d.names
    }

    /** Hết dẫn đường / máy thiếu bộ nhớ: bỏ các ô đang giữ. */
    fun trim() = synchronized(decoded) { decoded.clear(); viewCache = null; viewKey = "" }

    // ---------------------------------------------------------------- Tải ô

    private fun fromTiles(center: LatLon, radiusM: Int): List<Road> {
        val dLat = radiusM / 111_320.0
        val dLon = radiusM / (111_320.0 * cos(Math.toRadians(center.lat)).coerceAtLeast(0.1))
        val x0 = tileX(center.lon - dLon)
        val x1 = tileX(center.lon + dLon)
        val y0 = tileY(center.lat + dLat)
        val y1 = tileY(center.lat - dLat)
        val raw = ArrayList<RawLine>()
        val names = ArrayList<RawLine>()
        for (x in x0..x1) for (y in y0..y1) {
            addTile(x, y, raw, names)
        }
        return assemble(raw, names, center, radiusM * 1.5)
    }

    private fun tileX(lon: Double, z: Int = Z) = floor((lon + 180) / 360 * (1 shl z)).toInt()
    private fun tileY(lat: Double, z: Int = Z): Int {
        val r = Math.toRadians(lat)
        return floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * (1 shl z)).toInt()
    }

    private fun load(x: Int, y: Int, z: Int = Z): ByteArray {
        val f = cacheDir?.let { File(it, "tiles/$z/$x/$y.pbf") }
        if (f != null && f.exists() && System.currentTimeMillis() - f.lastModified() < CACHE_DAYS * 86_400_000L) {
            return f.readBytes()
        }
        val url = template().replace("{z}", z.toString()).replace("{x}", x.toString()).replace("{y}", y.toString())
        val bytes = gunzip(httpGet(url))
        if (f != null) try {
            f.parentFile?.mkdirs()
            f.writeBytes(bytes)
        } catch (_: Exception) {}
        return bytes
    }

    /** Đường dẫn ô có kèm ngày phát hành dữ liệu nên đổi theo thời gian: đọc lại từ TileJSON mỗi 12 giờ. */
    @Synchronized private fun template(): String {
        val now = System.currentTimeMillis()
        tileTemplate?.takeIf { now - templateAt < 12 * 3600_000L }?.let { return it }
        val saved = cacheDir?.let { File(it, "tiles/template.txt") }
        try {
            val json = org.json.JSONObject(String(gunzip(httpGet(TILEJSON)), Charsets.UTF_8))
            val t = json.getJSONArray("tiles").getString(0)
            tileTemplate = t
            templateAt = now
            try { saved?.parentFile?.mkdirs(); saved?.writeText(t) } catch (_: Exception) {}
            return t
        } catch (e: Exception) {
            // Mất mạng tạm thời: dùng đường dẫn đã lưu (ô cũ vẫn tải được)
            saved?.takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            throw IllegalStateException("không đọc được TileJSON: ${e.message}")
        }
    }

    private fun httpGet(url: String): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 15000
            conn.setRequestProperty("User-Agent", Net.AGENT)
            val code = conn.responseCode
            if (code != 200) throw IllegalStateException("HTTP $code")
            return Net.read(conn.inputStream)
        } finally {
            conn.disconnect()
        }
    }

    private fun gunzip(b: ByteArray): ByteArray =
        if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) Net.read(GZIPInputStream(b.inputStream())) else b

    // ---------------------------------------------------------------- Đọc ô (Mapbox Vector Tile)

    /** Một đường trong ô: toạ độ thế giới nguyên (dùng làm mã nút) và toạ độ địa lý. */
    class RawLine(val cls: String, val name: String?, val keys: LongArray, val pts: List<LatLon>)

    /** Đọc lớp transportation (đường) và transportation_name (tên đường) của một ô. */
    fun decode(tile: ByteArray, tx: Int, ty: Int, roads: MutableList<RawLine>, names: MutableList<RawLine>, z: Int = Z) {
        val t = com.jun.bandnav.band.Pb.parse(tile)
        for (layerBytes in t.all(3)) {
            val layer = com.jun.bandnav.band.Pb.parse(layerBytes)
            val lname = layer.string(1) ?: continue
            if (lname != "transportation" && lname != "transportation_name") continue
            val extent = (layer.uint(5) ?: 4096L).toInt()
            val keys = layer.all(3).map { String(it, Charsets.UTF_8) }
            val values = layer.all(4).map { valueOf(it) }
            for (fb in layer.all(2)) {
                val f = com.jun.bandnav.band.Pb.parse(fb)
                if ((f.uint(3) ?: 0L) != 2L) continue // chỉ LINESTRING
                val tags = HashMap<String, String>()
                f.bytes(2)?.let { packed ->
                    val v = varints(packed)
                    var k = 0
                    while (k + 1 < v.size) {
                        val key = keys.getOrNull(v[k].toInt())
                        val value = values.getOrNull(v[k + 1].toInt())
                        if (key != null && value != null) tags[key] = value
                        k += 2
                    }
                }
                val cls = tags["class"] ?: continue
                val name = if (lname == "transportation_name")
                    (tags["name:vi"] ?: tags["name"])?.takeIf { it.isNotBlank() } ?: continue
                else null
                val geom = f.bytes(4) ?: continue
                for (line in lines(varints(geom), tx, ty, extent, z)) {
                    val r = RawLine(cls, name, line.first, line.second)
                    if (lname == "transportation") roads.add(r) else names.add(r)
                }
            }
        }
    }

    private fun valueOf(b: ByteArray): String? {
        val m = com.jun.bandnav.band.Pb.parse(b)
        m.string(1)?.let { return it }
        return (m.uint(4) ?: m.uint(5) ?: m.uint(6))?.toString() ?: m.uint(7)?.let { (it != 0L).toString() }
    }

    private fun varints(b: ByteArray): LongArray {
        val out = ArrayList<Long>(b.size)
        var i = 0
        while (i < b.size) {
            var shift = 0
            var r = 0L
            while (true) {
                val x = b[i++].toInt() and 0xFF
                r = r or ((x and 0x7F).toLong() shl shift)
                if (x and 0x80 == 0) break
                shift += 7
            }
            out.add(r)
        }
        return out.toLongArray()
    }

    private fun zigzag(n: Long): Int = ((n ushr 1) xor -(n and 1)).toInt()

    /** Giải lệnh hình học MVT (MoveTo/LineTo) thành các đường. */
    private fun lines(cmds: LongArray, tx: Int, ty: Int, extent: Int, z: Int): List<Pair<LongArray, List<LatLon>>> {
        val out = ArrayList<Pair<LongArray, List<LatLon>>>()
        var cx = 0
        var cy = 0
        var keys = ArrayList<Long>()
        var pts = ArrayList<LatLon>()
        fun flush() {
            if (pts.size >= 2) out.add(keys.toLongArray() to pts)
            keys = ArrayList(); pts = ArrayList()
        }
        val world = extent.toDouble() * (1 shl z)
        var i = 0
        while (i < cmds.size) {
            val c = cmds[i++].toInt()
            val id = c and 7
            val count = c ushr 3
            when (id) {
                1, 2 -> repeat(count) {
                    if (i + 1 >= cmds.size) return out
                    cx += zigzag(cmds[i++]); cy += zigzag(cmds[i++])
                    if (id == 1) flush()
                    val wx = tx.toLong() * extent + cx
                    val wy = ty.toLong() * extent + cy
                    keys.add((wx shl 32) or (wy and 0xFFFFFFFFL))
                    val lon = wx / world * 360.0 - 180.0
                    val lat = Math.toDegrees(atan(sinh(PI * (1 - 2 * wy / world))))
                    pts.add(LatLon(lat, lon))
                }
                7 -> {}
                else -> return out
            }
        }
        flush()
        return out
    }

    // ---------------------------------------------------------------- Ghép thành Road

    private fun rankOf(cls: String): Int? = when (cls) {
        "motorway", "trunk", "primary" -> 0
        "secondary", "tertiary" -> 1
        "minor", "busway" -> 2
        "service", "track", "raceway" -> 3
        else -> null // path, rail, transit, ferry, aerialway...
    }

    private fun edge(a: Long, b: Long) = if (a < b) a to b else b to a

    /**
     * Bỏ phần trùng ở mép ô (vùng đệm), gắn tên đường theo cạnh trùng với lớp tên,
     * nhận vòng xoay theo hình (đường khép kín, ngắn).
     */
    fun assemble(raw: List<RawLine>, names: List<RawLine>, center: LatLon, keepM: Double): List<Road> {
        val nameOfEdge = HashMap<Pair<Long, Long>, String>()
        for (n in names) for (k in 1 until n.keys.size) nameOfEdge[edge(n.keys[k - 1], n.keys[k])] = n.name!!

        val seen = HashSet<Pair<Long, Long>>()
        val out = ArrayList<Road>()
        for (line in raw) {
            val rank = rankOf(line.cls) ?: continue
            if (line.pts.none { Geo.distance(it, center) < keepM }) continue
            // Cắt thành các đoạn chưa gặp (ô kề nhau có vùng đệm chồng lên)
            var startK = 0
            fun emit(endK: Int) {
                if (endK - startK < 1) return
                val keys = line.keys.copyOfRange(startK, endK + 1)
                val pts = line.pts.subList(startK, endK + 1)
                val votes = HashMap<String, Int>()
                for (k in 1 until keys.size) nameOfEdge[edge(keys[k - 1], keys[k])]?.let { votes[it] = (votes[it] ?: 0) + 1 }
                val name = votes.maxByOrNull { it.value }?.key
                val closed = keys.size >= 4 && keys.first() == keys.last()
                var len = 0.0
                for (k in 1 until pts.size) len += Geo.distance(pts[k - 1], pts[k])
                out.add(Road(keys, ArrayList(pts), rank, name, closed && len < 450))
            }
            for (k in 1 until line.keys.size) {
                if (!seen.add(edge(line.keys[k - 1], line.keys[k]))) {
                    emit(k - 1)
                    startK = k
                }
            }
            emit(line.keys.size - 1)
        }
        return out
    }
}
