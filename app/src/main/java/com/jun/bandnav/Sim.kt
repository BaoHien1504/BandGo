package com.jun.bandnav

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** Lần cuối nhận chỉ dẫn từ Google Maps (để màn Chạy thử nhắc khi chưa bắt đầu dẫn đường). */
object NavStatus {
    @Volatile var lastGuidanceAt = 0L
}

/** Ảnh vừa hiện lên band (để màn Chạy thử đối chiếu). */
object BandShot {
    @Volatile var bitmap: Bitmap? = null
    @Volatile var text: String = ""
    @Volatile var at: Long = 0L

    fun set(b: Bitmap, t: String) {
        bitmap = b; text = t; at = System.currentTimeMillis()
    }

    /** Band không còn hiện chỉ dẫn (đã trả mặt cũ / bắt đầu chuyến mới). */
    fun clear(t: String = "") {
        bitmap = null; text = t; at = System.currentTimeMillis()
    }
}

/**
 * Chạy thử: giả lập vị trí chạy dọc lộ trình, thử được cả chuyến mà không cần ra đường.
 * Lộ trình có bước rẽ: chỉ BandGo nhận vị trí giả ([inner]), chạy được ngay.
 * Lộ trình phải nhờ Google Maps dẫn đường: giả vị trí của cả máy, cần chọn BandGo làm "ứng dụng vị trí mô phỏng"
 * trong Tùy chọn nhà phát triển.
 */
object Sim {
    enum class State { IDLE, RUNNING, PAUSED }

    @Volatile var state = State.IDLE; private set
    /** Quãng đã chạy trên lộ trình (m). */
    @Volatile var along = 0.0; private set
    @Volatile var speedKmh = 30; set(v) { field = v.coerceIn(5, 120) }
    /** Khi đang chạy thử: true = gửi lên band như thật, false = chỉ dựng ảnh để xem trong app. */
    @Volatile var sendToBand = true
    /** Đang chạy thử ở chế độ chỉ xem trước (không gửi Bluetooth). */
    val previewOnly: Boolean get() = state != State.IDLE && !sendToBand
    @Volatile var pos: LatLon? = null; private set
    /** Đang mô phỏng trong app: vị trí thật bị bỏ qua, phần dẫn đường chỉ dùng [fix]. */
    @Volatile var inner = false; private set
    /** Vị trí giả mới nhất khi mô phỏng trong app. */
    @Volatile var fix: Location? = null; private set
    @Volatile var trip: TripRoute? = null; private set
    @Volatile var error: String? = null; private set
    /** Lúc bắt đầu lần chạy hiện tại (ms). */
    @Volatile var startedAt = 0L; private set

    private var thread: Thread? = null
    private val providers = buildList {
        add(LocationManager.GPS_PROVIDER)
        add(LocationManager.NETWORK_PROVIDER)
        if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
    }

    /**
     * Bắt đầu (hoặc chạy tiếp) theo lộ trình [t].
     * @return null nếu chạy được, ngược lại là lý do (thường là chưa chọn app vị trí mô phỏng).
     */
    @Synchronized
    fun start(ctx: Context, t: TripRoute, log: (String) -> Unit): String? {
        if (state == State.PAUSED && trip?.createdAt == t.createdAt) { state = State.RUNNING; return null }
        stop(ctx)
        gen++   // việc trả vị trí thật của lần trước (nếu còn dở) thì thôi
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val own = t.steps.isNotEmpty()
        if (!own) rememberHome(ctx, lm)
        var ok = if (own) 1 else 0
        if (!own) for (p in providers) {
            try {
                try { lm.removeTestProvider(p) } catch (_: Exception) {}
                @Suppress("DEPRECATION")
                lm.addTestProvider(p, false, false, false, false, true, true, true, 1, 1)
                lm.setTestProviderEnabled(p, true)
                ok++
            } catch (e: SecurityException) {
                return "Chưa chọn BandGo làm ứng dụng vị trí mô phỏng"
            } catch (e: Exception) {
                log("Giả lập: bỏ qua nguồn $p (${e.message})")
            }
        }
        if (ok == 0) return "Không tạo được vị trí mô phỏng"
        if (!own) { Prefs(ctx).simOn = true; TurnNotifier.showSim(ctx) }
        fix = null; inner = own
        trip = t; along = 0.0; error = null; state = State.RUNNING
        startedAt = System.currentTimeMillis()
        BandShot.clear()
        log("Chạy thử: bắt đầu theo lộ trình ${t.destName ?: ""} (${"%.1f".format(t.length / 1000)}km), ${speedKmh}km/h")
        val th = Thread({ loop(ctx.applicationContext, lm, log) }, "sim")
        thread = th
        th.start()
        return null
    }

    fun pause() { if (state == State.RUNNING) state = State.PAUSED }

    @Synchronized
    fun stop(ctx: Context) {
        val was = state != State.IDLE
        state = State.IDLE
        thread?.interrupt(); thread = null
        if (inner) {
            inner = false; fix = null; pos = null
            // Đang đi thật mà xem mô phỏng xen giữa: dẫn đường lại theo chỗ đứng thật
            if (was && SelfNav.active && !SelfNav.withSim) SelfNav.restart = true
            if (was) gen++
        } else if (was) giveBack(ctx.applicationContext)
    }

    /** Lần trước app bị tắt ngang lúc đang chạy thử: vị trí giả có thể còn treo trong máy, dọn khi mở lại app. */
    @Synchronized
    fun cleanUp(ctx: Context) {
        if (state == State.IDLE && Prefs(ctx).simOn) giveBack(ctx.applicationContext)
    }

    /** Tăng mỗi lần bắt đầu / dừng, để việc trả vị trí đang làm dở biết mà thôi. */
    @Volatile private var gen = 0

    @Suppress("DEPRECATION")
    private fun isMock(l: Location) = if (Build.VERSION.SDK_INT >= 31) l.isMock else l.isFromMockProvider

    /** Ghi nhớ chỗ đang đứng thật trước khi phát vị trí giả. */
    private fun rememberHome(ctx: Context, lm: LocationManager) {
        val now = System.currentTimeMillis()
        val real = (providers + LocationManager.PASSIVE_PROVIDER).mapNotNull {
            try { lm.getLastKnownLocation(it) } catch (_: SecurityException) { null } catch (_: IllegalArgumentException) { null }
        }.filter { !isMock(it) && now - it.time < HOME_MAX_MS }.maxByOrNull { it.time } ?: return
        Prefs(ctx).simHome = Triple(real.latitude, real.longitude, real.time)
    }
    private const val HOME_MAX_MS = 12 * 3600_000L

    /**
     * Trả vị trí về chỗ thật. Chỉ gỡ vị trí giả thì Android và Google Maps vẫn nhớ điểm giả cuối cùng tới khi GPS bắt lại
     * được (trong nhà có khi rất lâu), nên phát chỗ thật vài lần trước khi gỡ, rồi xin ngay một vị trí mới.
     */
    @android.annotation.SuppressLint("MissingPermission")
    private fun giveBack(ctx: Context) {
        val my = ++gen
        val prefs = Prefs(ctx)
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        Thread({
            try {
                // Chờ dừng dẫn đường hẳn, kẻo vị trí nhảy về làm app tưởng lệch tuyến mà tính lại lộ trình
                var n = 0
                while (SelfNav.active && SelfNav.withSim && n++ < 15 && gen == my) Thread.sleep(100)
                val home = prefs.simHome?.takeIf { System.currentTimeMillis() - it.third < HOME_MAX_MS }
                if (home != null) repeat(4) {
                    if (gen != my) return@Thread
                    emit(lm, LatLon(home.first, home.second), 0.0, 0.0, 20f)
                    Thread.sleep(400)
                }
                synchronized(this) {
                    if (gen != my) return@Thread
                    for (p in providers) try { lm.removeTestProvider(p) } catch (_: Exception) {}
                    prefs.simOn = false
                    prefs.simHome = null   // chỉ cần trong lúc mô phỏng
                    pos = null
                }
                TurnNotifier.cancelSim(ctx)
                prefs.log(if (home != null) "Chạy thử: đã trả vị trí về chỗ thật" else "Chạy thử: đã tắt vị trí giả, chờ GPS thật")
                for (p in providers) try {
                    if (!lm.isProviderEnabled(p)) continue
                    if (Build.VERSION.SDK_INT >= 30) lm.getCurrentLocation(p, null, ctx.mainExecutor) {}
                    else @Suppress("DEPRECATION") lm.requestSingleUpdate(p, object : android.location.LocationListener {
                        override fun onLocationChanged(l: Location) {}
                        @Deprecated("Deprecated in Java") override fun onStatusChanged(p: String?, s: Int, b: android.os.Bundle?) {}
                        override fun onProviderEnabled(p: String) {}
                        override fun onProviderDisabled(p: String) {}
                    }, android.os.Looper.getMainLooper())
                } catch (_: Exception) {}
            } catch (_: InterruptedException) {}
        }, "sim-back").start()
    }

    private fun loop(ctx: Context, lm: LocationManager, log: (String) -> Unit) {
        val t = trip ?: return
        var last = SystemClock.elapsedRealtime()
        try {
            while (state != State.IDLE && !Thread.currentThread().isInterrupted) {
                val now = SystemClock.elapsedRealtime()
                val dt = (now - last) / 1000.0
                last = now
                if (state == State.RUNNING) {
                    // Chậm lại ở khúc cua gắt phía trước (như chạy thật)
                    var v = speedKmh / 3.6
                    for (ahead in listOf(10.0, 25.0, 40.0)) {
                        if (abs(t.turnAngle(along + ahead, 15.0)) > 40) { v = min(v, 15 / 3.6); break }
                    }
                    along = min(t.length, along + v * dt)
                    push(lm, t, if (along >= t.length) 0.0 else v)
                    if (along >= t.length) {
                        log("Chạy thử: đã tới cuối lộ trình")
                        // Giữ vị trí ở đích thêm một lúc để Google Maps báo đến nơi
                        // (không có ai đang dẫn đường thì khỏi chờ)
                        for (i in 0 until 20) {
                            if (state == State.IDLE) return
                            if (i >= 3 && !SelfNav.active && !TurnEngine.navigating) break
                            push(lm, t, 0.0); Thread.sleep(1000)
                        }
                        stop(ctx)
                        return
                    }
                } else {
                    push(lm, t, 0.0)   // đang tạm dừng: vẫn phát vị trí để không mất tín hiệu
                }
                Thread.sleep(1000)
            }
        } catch (_: InterruptedException) {
        } catch (e: Exception) {
            error = e.message
            log("Chạy thử lỗi: ${e.message}")
            stop(ctx)
        }
    }

    private fun push(lm: LocationManager, t: TripRoute, speed: Double) {
        val p = t.pointAt(along)
        pos = p
        emit(lm, p, speed, t.headingAt(along + 5), 4f)
    }

    private fun emit(lm: LocationManager, p: LatLon, speed: Double, bearing: Double, acc: Float) {
        for (prov in if (inner) listOf(LocationManager.GPS_PROVIDER) else providers) {
            val l = Location(prov).apply {
                latitude = p.lat; longitude = p.lon; altitude = 10.0
                accuracy = acc
                this.speed = speed.toFloat()
                this.bearing = ((bearing % 360 + 360) % 360).toFloat()
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                if (Build.VERSION.SDK_INT >= 26) {
                    bearingAccuracyDegrees = 5f; speedAccuracyMetersPerSecond = 0.5f; verticalAccuracyMeters = 3f
                }
            }
            if (inner) { fix = l; LocationHub.feed(l) }
            else try { lm.setTestProviderLocation(prov, l) } catch (_: Exception) {}
        }
    }
}

/** Vẽ bản đồ đối chiếu trong app (hướng bắc lên trên). */
object SimMap {
    private class Colors(val bg: Int, val road: Int, val roadMajor: Int, val route: Int, val edge: Int, val passed: Int, val other: Int, val otherEdge: Int, val label: Int, val dots: Int)
    private val DAY = Colors(
        0xFFF3EFE6.toInt(), 0xFFC9CED9.toInt(), 0xFFB3BACB.toInt(), 0xFF3B2BE6.toInt(), 0xFF16107A.toInt(),
        0xFF9AA0AE.toInt(), 0xFFB9C6E8.toInt(), 0xFF7C8FB8.toInt(), 0xFF3C4043.toInt(), 0xFF5F6368.toInt(),
    )
    private val NIGHT = Colors(
        0xFF151D26.toInt(), 0xFF2F3B48.toInt(), 0xFF435262.toInt(), 0xFF7F9BFF.toInt(), 0xFF24368F.toInt(),
        0xFF66717E.toInt(), 0xFF41507A.toInt(), 0xFF5A6CA0.toInt(), 0xFFD5DDE5.toInt(), 0xFFB4BEC9.toInt(),
    )
    private const val ME = 0xFF1A73E8.toInt()

    /** Tỉ lệ khung bản đồ (rộng / cao), để giao diện chừa sẵn chỗ. */
    const val RATIO = 1080f / 768f

    /**
     * @param follow true = quanh vị trí hiện tại (bán kính ~450 m, có đường xá), false = cả lộ trình.
     * @param others các tuyến khác (vẽ mờ phía dưới, dùng khi xem trước để chọn tuyến).
     */
    fun draw(t: TripRoute, along: Double, follow: Boolean, w: Int = 1080, h: Int = 768, others: List<List<LatLon>> = emptyList(), night: Boolean = false): Bitmap {
        val col = if (night) NIGHT else DAY
        /** Nét vẽ theo cỡ ảnh. */
        val u = w / 900f
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(col.bg)
        val me = t.pointAt(along)
        val center: LatLon
        val pxPerM: Double
        if (follow) {
            center = me; pxPerM = w / 900.0
        } else {
            var minLa = 90.0; var maxLa = -90.0; var minLo = 180.0; var maxLo = -180.0
            for (p in t.points + others.flatten() + t.dest) { minLa = min(minLa, p.lat); maxLa = max(maxLa, p.lat); minLo = min(minLo, p.lon); maxLo = max(maxLo, p.lon) }
            center = LatLon((minLa + maxLa) / 2, (minLo + maxLo) / 2)
            val hM = (maxLa - minLa) * 111_320 + 1
            val wM = (maxLo - minLo) * 111_320 * cos(Math.toRadians(center.lat)) + 1
            // Chuyến rất ngắn: không phóng to quá, để còn thấy đường xung quanh
            pxPerM = min(min((w - 110) / wM, (h - 130) / hM), 3.0)
        }
        val k = cos(Math.toRadians(center.lat))
        fun x(p: LatLon) = (w / 2 + (p.lon - center.lon) * 111_320 * k * pxPerM).toFloat()
        fun y(p: LatLon) = (h / 2 - (p.lat - center.lat) * 111_320 * pxPerM).toFloat()
        fun path(pts: List<LatLon>) = Path().apply { pts.forEachIndexed { i, p -> if (i == 0) moveTo(x(p), y(p)) else lineTo(x(p), y(p)) } }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

        val shownRoads: List<Road>
        if (follow) {
            val roads = try { MapTiles.roadsAround(me, 700) } catch (_: Exception) { emptyList() }
            for (rank in 3 downTo 0) {
                stroke.color = if (rank <= 1) col.roadMajor else col.road
                stroke.strokeWidth = floatArrayOf(16f, 12f, 8f, 5f)[rank] * u
                for (r in roads) if (r.rank == rank) c.drawPath(path(r.points), stroke)
            }
            shownRoads = roads
        } else {
            // Toàn tuyến: đường phủ kín cả khung (không chỉ dọc lộ trình), nét mảnh theo tỉ lệ
            val dLat = h / 2 / pxPerM / 111_320
            val dLon = w / 2 / pxPerM / (111_320 * k)
            val view = try {
                MapTiles.roadsInView(center.lat - dLat, center.lon - dLon, center.lat + dLat, center.lon + dLon)
            } catch (_: Exception) { null }
            // Mất mạng: dùng tạm các ô đã tải sẵn dọc lộ trình
            val roads = view?.roads?.takeIf { it.isNotEmpty() } ?: try { MapTiles.roadsAlong(t.points) } catch (_: Exception) { emptyList() }
            val scale = (pxPerM * 8).toFloat().coerceIn(0.35f, 1f) * (if (pxPerM > 1) 1.6f else 1f) * u
            // Nhìn càng rộng càng bỏ bớt đường nhỏ cho đỡ rối
            val maxRank = if (pxPerM > 0.5) 3 else if (pxPerM > 0.16) 2 else 1
            for (rank in maxRank downTo 0) {
                // Nhìn rộng: chỉ đường chính tô đậm, đường nhánh nhạt hơn
                stroke.color = if (rank == 0 || (rank == 1 && pxPerM > 0.5)) col.roadMajor else col.road
                stroke.strokeWidth = floatArrayOf(9f, 7f, 4.5f, 3f)[rank] * scale
                for (r in roads) if (r.rank == rank) c.drawPath(path(r.points), stroke)
            }
            // Tuyến càng dài càng chỉ ghi tên đường lớn
            val nameRank = if (pxPerM > 0.5) 3 else if (pxPerM > 0.3) 2 else 1
            shownRoads = (view?.names?.takeIf { it.isNotEmpty() } ?: roads).filter { it.rank <= nameRank }
        }
        val routeW = (if (follow) 14f else 8f) * u
        // Tuyến khác: xanh nhạt, nằm dưới tuyến đang chọn
        for (o in others) {
            stroke.color = col.otherEdge; stroke.strokeWidth = routeW + 3
            c.drawPath(path(o), stroke)
            stroke.color = col.other; stroke.strokeWidth = routeW
            c.drawPath(path(o), stroke)
        }
        // Đoạn đã chạy (xám) và đoạn còn lại (xanh)
        stroke.color = col.passed; stroke.strokeWidth = routeW
        c.drawPath(path(t.slice(0.0, along)), stroke)
        val rest = t.slice(along, t.length)
        stroke.color = col.edge; stroke.strokeWidth = routeW + 4
        c.drawPath(path(rest), stroke)
        stroke.color = col.route; stroke.strokeWidth = routeW
        c.drawPath(path(rest), stroke)
        // Điểm đến nằm cách mặt đường: nối bằng nét chấm từ cuối lộ trình tới ghim (đoạn đi bộ)
        t.points.lastOrNull()?.let { e ->
            if (kotlin.math.hypot(x(e) - x(t.dest), y(e) - y(t.dest)) > 16f * u) {
                val dots = Paint(stroke).apply {
                    color = col.dots; strokeWidth = 7f * u
                    pathEffect = android.graphics.DashPathEffect(floatArrayOf(0.1f, 14f * u), 0f)
                }
                c.drawPath(path(listOf(t.dest, e)), dots)
            }
        }
        // Tên đường: đường trong lộ trình được ưu tiên, không đè lên lộ trình, ghim và mũi tên vị trí
        run {
            val pr = 40f * u
            fun around(p: LatLon, up: Float) = android.graphics.RectF(x(p) - pr, y(p) - pr - up, x(p) + pr, y(p) + pr)
            fun plain(n: String) = fold(n).removePrefix("duong ").trim()
            val streets = t.steps.mapNotNull { it.street }.flatMap { it.split("/") }.map { plain(it) }.filter { it.isNotBlank() }.toSet()
            val screen = (t.points + t.dest).map { x(it) to y(it) }
            TurnRenderer.drawLabels(
                c, shownRoads, { x(it) to y(it) }, screen, { r -> r.name?.let { plain(it) in streets } == true },
                listOf(around(me, 0f), around(t.dest, 20f * u)), col.label, col.bg,
                visible = android.graphics.RectF(14f, 14f, w - 14f, h - 14f),
                size = 27f * u, max = if (follow) 7 else 9,
                search = true, avoid = others.map { o -> o.map { x(it) to y(it) } },
            )
        }
        // Điểm đến
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        run {
            val px = x(t.dest); val py = y(t.dest); val r = (if (follow) 15f else 13f) * u; val cy = py - r * 2
            val pin = Path().apply {
                moveTo(px, py)
                cubicTo(px - r * 0.4f, py - r * 0.7f, px - r, cy + r * 0.5f, px - r, cy)
                arcTo(android.graphics.RectF(px - r, cy - r, px + r, cy + r), 180f, 180f, false)
                cubicTo(px + r, cy + r * 0.5f, px + r * 0.4f, py - r * 0.7f, px, py)
                close()
            }
            c.drawPath(pin, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f * u; color = Color.WHITE })
            fill.color = 0xFFEA4335.toInt(); c.drawPath(pin, fill)
            fill.color = 0xFFB31412.toInt(); c.drawCircle(px, cy, r * 0.36f, fill)
        }
        // Vị trí: mũi tên theo hướng đi
        val heading = Math.toRadians(t.headingAt(along + 5))
        val cx = x(me); val cy = y(me); val r = (if (follow) 22f else 16f) * u
        fun pt(a: Double, rr: Float) = Pair(cx + (rr * Math.sin(heading + a)).toFloat(), cy - (rr * Math.cos(heading + a)).toFloat())
        val (ax, ay) = pt(0.0, r); val (bx, by) = pt(Math.toRadians(140.0), r * 0.85f)
        val (mx, my) = pt(Math.PI, r * 0.35f); val (dx, dy) = pt(Math.toRadians(-140.0), r * 0.85f)
        val arrow = Path().apply { moveTo(ax, ay); lineTo(bx, by); lineTo(mx, my); lineTo(dx, dy); close() }
        fill.color = Color.WHITE
        c.drawCircle(cx, cy, r + 4, fill)
        fill.color = ME
        c.drawPath(arrow, fill)
        return bmp
    }
}
