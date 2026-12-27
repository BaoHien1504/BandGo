package com.jun.bandnav

import android.graphics.Bitmap
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import com.jun.bandnav.band.BandBuzz
import com.jun.bandnav.band.BandLink
import java.util.concurrent.Executors

/**
 * Nhận chỉ dẫn từ Google Maps, quyết định khi nào gửi, dựng ảnh và gửi lên band.
 * Mọi việc nặng (mạng, vẽ) chạy trên một luồng riêng, lần lượt từng việc.
 */
class TurnEngine(private val ctx: Context) {
    companion object {
        /** Gửi lại khi còn khoảng này (mét) để cập nhật khoảng cách. */
        const val NEAR_M = 100
        /** Khoảng nghỉ tối thiểu giữa hai lần kết nối gửi lên band. */
        const val MIN_GAP_MS = 3000L
        /** Qua mốc km chẵn nhưng mới gửi cách đây chưa tới ngần này mét thì thôi. */
        const val KM_MIN_GAP_M = 200
        /** Chỗ tách làn (giữ trái / phải, vào nhánh): báo thêm một lần từ xa vì phải chuyển làn từ trước. */
        const val LANE_EARLY_M = 600
        val LANE_MOVES = setOf(Maneuver.KEEP_LEFT, Maneuver.KEEP_RIGHT, Maneuver.RAMP_LEFT, Maneuver.RAMP_RIGHT)
        /** Bước "đến nơi" còn dưới ngần này mét: chờ tối đa [ARRIVE_WAIT_MS] xem có tới luôn không. */
        const val ARRIVE_SOON_M = 60
        const val ARRIVE_WAIT_MS = 8000
        /** Xa hơn mức này thì vẽ bản đồ quanh chỗ mình thay vì quanh ngã rẽ (ước lượng vị trí ngã rẽ không còn đúng). */
        const val MAP_MAX_M = 700
        /** Ra khỏi đường có camera chưa tới chừng này mét mà vào đường khác cũng có camera thì không rung lại. */
        const val CAM_GAP_M = 150
        /** Trả mặt đồng hồ bị lỗi (band bận, mất kết nối): chờ chừng này rồi thử lại. */
        private val RESTORE_WAITS = longArrayOf(5000, 10_000, 20_000)
        /** Mẫu ngã 5, 6, 7 để xem thử HUD. */
        val WAYS = mapOf(
            "way5" to Triple(Maneuver.SLIGHT_RIGHT, "Lý Thái Tổ", JunctionShape(60.0, listOf(-85.0, -20.0, 110.0), false)),
            "way6" to Triple(Maneuver.RIGHT, "Nguyễn Trãi", JunctionShape(110.0, listOf(-115.0, -60.0, 0.0, 60.0), false)),
            "way7" to Triple(Maneuver.ROUNDABOUT, "Lối ra 5 · Hồng Bàng", JunctionShape(-60.0, listOf(-110.0, -20.0, 30.0, 75.0, 125.0), true)),
        )
        /** Đang dẫn đường, hoặc vừa xong và còn đang trả mặt đồng hồ. */
        @Volatile var navigating = false; private set
    }

    private val prefs = Prefs(ctx)

    init {
        MapTiles.cacheDir = ctx.cacheDir
    }
    private val worker = Executors.newSingleThreadExecutor()

    private var lastSample: Location? = null
    @Volatile private var lastSendEnd = 0L

    // ---------------------------------------------------------------- Khi nào gửi

    /** Các lần gửi cho một bước: lúc bước mới xuất hiện, lúc tới mốc báo (rung), lúc còn ~100 m. */
    private enum class Stage { NEXT, ALERT, NEAR, KM, EARLY, TUNNEL, HUD }

    /** Cỡ mốc đang dùng (đổi trong Cài đặt giữa chuyến thì đếm lại). */
    private var farUsed = 0
    /** Mốc (làm tròn lên, theo cỡ đã chọn) của lần xét trước trong bước hiện tại; qua mốc nhỏ hơn thì gửi lại. */
    private var kmBand: Int? = null

    /** Đã tới nơi (tự dẫn đường): bỏ các lần gửi đang chờ, nhường cho màn hình đến nơi. */
    @Volatile private var arriving = false

    /** Khoảng cách lúc gửi lần gần nhất trong bước hiện tại. */
    private var sentDist: Int? = null

    /** Đã ghi dòng bắt đầu chuyến vào nhật ký. */
    private var tripMarked = false

    private var stepKey: String? = null
    private val sent = HashSet<Stage>()
    private var lastLogged: String? = null
    private var distKey: String? = null
    private var distAt = 0L

    /** Màu màn hình band lúc này. Không truyền vị trí thì dùng vị trí gần nhất biết được. */
    fun bandColors(loc: Location? = null): BandColors {
        val l = loc ?: try { bestLocation(86_400_000L) } catch (e: Exception) { null }
        return BandColors.of(prefs, l?.let { LatLon(it.latitude, it.longitude) })
    }

    /** Gọi mỗi khi thông báo dẫn đường của Google Maps thay đổi. */
    fun onGuidance(g0: Guidance) {
        NavStatus.lastGuidanceAt = System.currentTimeMillis()
        // Chạy thử có công tắc "Gửi lên band" riêng: luôn vẽ ảnh để xem trong app
        if (!prefs.enabled && Sim.state == Sim.State.IDLE) return
        navigating = true
        // Bước cuối Google Maps chỉ ghi tên điểm đến ("60 m · Yamaha An Phú"): nhận ra là "đến nơi" nhờ lộ trình chia sẻ
        val g = arrivalByName(g0)
        if (!tripMarked) {
            tripMarked = true
            arriving = false
            GoongUsage.tripStarted()
            // Chuyến do Google Maps dẫn (tự dẫn đường thì NavService đã đánh dấu)
            if (!SelfNav.active) prefs.log(LogBook.TRIP_MARK + (TripStore.get(prefs)?.destName ?: ""))
        }
        startLiveLocation()
        rememberLocation()
        val line = "${g.distanceText ?: "?"} · ${g.instruction}" + (g.thenText?.let { " · sau đó: $it" } ?: "")
        if (g.key != stepKey || (g.distanceM == null) != (lastLogged?.startsWith("?") ?: true)) {
            if (line != lastLogged) prefs.log((if (SelfNav.active) "Dẫn đường: " else "Maps: ") + line)
            lastLogged = line
        }
        if (g.maneuver == Maneuver.UNKNOWN) return
        lastManeuver = g.maneuver
        if (g.distanceM != null || g.maneuver == Maneuver.ARRIVE) lastDist = g.distanceM
        if (!g.street.isNullOrBlank()) lastStreet = g.street

        // Lọc nhiễu: Google Maps có lúc chen một chỉ dẫn không ghi số mét giữa các cập nhật của bước hiện tại
        val now = SystemClock.elapsedRealtime()
        if (g.distanceM == null && distKey != null && distKey != g.key && now - distAt < 30_000) return
        if (g.distanceM != null) { distKey = g.key; distAt = now }
        lastGuide = g

        if (g.key != stepKey) {
            // Google Maps đổi cách ghi cùng một ngã rẽ ("về hướng Trần Não" → "vào Trần Não"): giữ nguyên các mốc đã gửi
            val same = g.stepId == null && g.maneuver == stepManeuver && namesOverlap(g, stepNames) &&
                (g.distanceM == null || stepDist == null || g.distanceM <= stepDist!! + 60)
            if (!same) { sent.clear(); kmBand = null; sentDist = null } else prefs.log("Cùng ngã rẽ, Google Maps chỉ đổi cách ghi")
            stepKey = g.key
        }
        stepManeuver = g.maneuver
        stepNames = g.streetNames().map { fold(it) }
        if (g.distanceM != null) stepDist = g.distanceM
        val d = g.distanceM
        val speed = currentSpeed()
        val alert = alertFor(speed)
        // Còn xa: mỗi khi qua một mốc đã chọn (500 m: 2 km → 1,5 km → 1 km → 500 m) thì cập nhật band
        val plan = prefs.updatePlan
        val far = plan.far
        if (far != farUsed) { farUsed = far; kmBand = null }
        val band = if (far <= 0) null else d?.let { Math.ceil(it / far.toDouble()).toInt() }
        val trip = if (SelfNav.active) TripStore.get(prefs)?.takeIf { it.createdAt == SelfNav.turnTrip } else null
        val turnAt = SelfNav.turnAlong
        val tunnel = trip != null && turnAt != null && ThuThiem.turnAfterExit(trip, SelfNav.along, turnAt)
        // Đã báo chỗ rẽ sau hầm thì giữ nguyên màn hình đó tới khi ra hầm
        val crossedKm = d != null && Stage.TUNNEL !in sent && far > 0 && sent.isNotEmpty() &&
            kmBand != null && band != null && band < kmBand!! && d > alert + 50 && plan.farOk(d) &&
            // Vừa gửi ở 1,1km thì khỏi gửi lại ở 1km
            (sentDist?.let { it - d >= plan.farGap } ?: true)
        if (band != null) kmBand = band
        val stage = when {
            d != null && d <= alert && Stage.ALERT !in sent -> Stage.ALERT
            tunnel && d != null && Stage.TUNNEL !in sent -> Stage.TUNNEL
            d != null && g.maneuver in LANE_MOVES && d <= LANE_EARLY_M && d >= alert + 150 && Stage.EARLY !in sent -> Stage.EARLY
            crossedKm -> Stage.KM
            d != null && d <= NEAR_M && alert >= NEAR_M + 80 && plan.last100 && Stage.NEAR !in sent -> Stage.NEAR
            prefs.showNextStep && sent.isEmpty() -> Stage.NEXT
            // HUD: cập nhật số mét dày hơn khi gần tới. Band đang bận thì chờ, để lúc gửi là số mới nhất
            // Mức "Dày", "Tự chọn": mốc từ 500 m trở vào, dùng cho cả bản đồ lẫn HUD
            (plan.marks.isNotEmpty() || (!prefs.sendImage && plan.classicHud)) && d != null && sent.isNotEmpty() && (Stage.TUNNEL !in sent || Stage.ALERT in sent) &&
                !(g.maneuver == Maneuver.ARRIVE && d <= ARRIVE_SOON_M) && !sending && !pending.waiting && now - lastSendEnd >= MIN_GAP_MS &&
                (if (plan.classicHud) HudSteps.due(d, sentDist, speed, alert, Stage.ALERT in sent, plan.last100)
                else plan.due(d, sentDist, speed, alert, Stage.ALERT in sent)) -> Stage.HUD
            else -> null
        }
        if (d != null && d > alert && d <= alert + 2000) prefetch(g, d)
        loadShape(g)
        stage ?: return
        if (stage == Stage.ALERT && prefs.adaptiveAlert && speed != null && speed >= 2.0) {
            prefs.log("Báo trước: mốc ${alert}m theo tốc độ ${(speed * 3.6).toInt()}km/h")
        }
        // Gửi ở mốc lớn hơn thì coi như đã qua các mốc nhỏ hơn
        when (stage) {
            Stage.ALERT -> { sent += Stage.NEXT; sent += Stage.ALERT; if (d != null && d <= NEAR_M) sent += Stage.NEAR }
            Stage.TUNNEL -> { sent += Stage.NEXT; sent += Stage.TUNNEL; prefs.log("Sắp vào hầm Thủ Thiêm: báo trước chỗ rẽ sau hầm") }
            Stage.EARLY -> {
                sent += Stage.NEXT; sent += Stage.EARLY
                val p = if (trip != null && turnAt != null) trip.pointAt(turnAt) else null
                prefs.log("Báo sớm chỗ tách làn" + (p?.let { " (${"%.5f, %.5f".format(java.util.Locale.ROOT, it.lat, it.lon)})" } ?: ""))
            }
            Stage.HUD -> if (d != null && d <= NEAR_M) sent += Stage.NEAR
            Stage.KM -> prefs.log("Qua mốc ${SelfNavigator.distText(band!! * far)}, cập nhật band")
            else -> sent += stage
        }
        if (d != null) sentDist = d
        val loc = bestLocation()
        val bearing = travelBearing(loc)
        // Gần ngã rẽ: vẽ quanh ngã rẽ (ước lượng theo hướng đi + khoảng cách). Xa: vẽ quanh chỗ mình, đi tiếp theo đường.
        val nearTurn = d != null && d <= MAP_MAX_M
        if (SelfNav.active && g.maneuver == Maneuver.ARRIVE && d != null && d <= ARRIVE_SOON_M) {
            // Còn vài chục mét là tới: rung ngay, còn ảnh thì chờ xem có tới nơi luôn không,
            // để màn hình đến nơi lên band ngay thay vì xếp hàng sau ảnh "30m"
            submit(if (stage == Stage.ALERT) turnAlert(g) else null) { alert ->
                if (alert != null && !Sim.previewOnly) alertAlone(alert)
                var waited = 0
                while (!arriving && !stale() && !pending.waiting && waited < ARRIVE_WAIT_MS) { SystemClock.sleep(200); waited += 200 }
                if (!arriving && !stale() && !pending.waiting) buildAndSend(g, loc, bearing, nearTurn, null, near = true)
            }
            return
        }
        val shown = if (stage == Stage.TUNNEL) g.copy(distanceText = "khi ra hầm") else g
        val alerting = stage == Stage.ALERT || stage == Stage.EARLY || stage == Stage.TUNNEL
        val near = Stage.ALERT in sent   // HUD: đã tới mốc báo rẽ thì đổi nền
        submit(if (alerting) turnAlert(shown) else null) { alert -> buildAndSend(shown, loc, bearing, nearTurn, alert, near) }
    }

    // ---------------------------------------------------------------- Biển tốc độ, camera phạt nguội

    private val camWatch = CamWatch(CAM_GAP_M)
    /** Màn hình band đang hiện hình camera. */
    @Volatile private var camOnBand = false
    /** Số mét tới nút camera đang hiện trên band, null nếu không hiện số. */
    @Volatile private var camShown: Int? = null
    @Volatile private var submittedAt = 0L

    /** Biển cần hiện trên band lúc này (chỉ khi BandGo tự dẫn đường). */
    private fun bandSigns(): BandSigns? {
        if (!SelfNav.active) return null
        val s = RoadSigns.current ?: return null
        val a = SelfNav.along
        val limit = if (prefs.showSpeed) s.limitAt(a) else null
        val cam = if (prefs.showCam) s.camAt(a) else null
        // Làm tròn 50m: hình trên band đứng yên giữa hai lần gửi, ghi số lẻ chỉ gây hiểu lầm
        val left = cam?.left(a)?.let { (Math.round(it / 50) * 50).toInt().coerceAtLeast(50) }
        return if (limit == null && cam == null) null else BandSigns(limit, cam != null, left)
    }

    /** Gọi mỗi lần có vị trí mới khi tự dẫn đường, sau [onGuidance]: rung khi vào đường có camera, dọn hình khi đã ra khỏi. */
    fun checkCamera() {
        if (arriving || (!prefs.enabled && Sim.state == Sim.State.IDLE)) return
        val s = RoadSigns.current ?: return
        val g = SelfNav.guidance ?: return
        val a = SelfNav.along
        val cam = if (prefs.showCam) s.camAt(a) else null
        val due = camWatch.due(s.tripId, a, cam)
        // Đang có việc gửi khác chờ (thường là báo rẽ): nhường, lần có vị trí kế tiếp xét lại
        if (pending.waiting || SystemClock.elapsedRealtime() - submittedAt < 1500) return
        if (cam != null && due) {
            camWatch.done(a, cam)
            prefs.log((if (cam.junction) "Sắp tới camera phạt nguội: " else "Vào đường có camera phạt nguội: ") + cam.name)
            val alert = Alert(BandBuzz.camera(prefs.camPulses), { SelfNav.active && SelfNav.along <= cam.to }) { TurnNotifier.showCamera(ctx, cam) }
            if (!resend(g, alert) && !Sim.previewOnly) submit(alert) { it?.let(::alertAlone) }
        } else if (cam == null && camOnBand && camWatch.out) {
            camOnBand = false
            resend(g)
        } else camShown?.let { shown ->
            // Đang hiện số mét: gần tới thì đổi số một lần, qua nút thì bỏ số. Không rung
            if (sending || SystemClock.elapsedRealtime() - lastSendEnd < MIN_GAP_MS) return
            val left = cam?.left(a)
            if (left == null || (left in 50.0..125.0 && shown > 150) || left > shown + 100) { camShown = null; resend(g) }
        }
    }

    private val still = StillWatch()
    /** Chỉ dẫn gần nhất từ Google Maps (tự dẫn đường thì lấy [SelfNav.guidance]). */
    private var lastGuide: Guidance? = null

    /** Đứng yên một lúc (đèn đỏ, kẹt xe): gửi lại màn hình theo đúng chỗ đang đứng, không rung. */
    private fun checkStill(loc: Location) {
        val now = SystemClock.elapsedRealtime()
        if (!still.update(LatLon(loc.latitude, loc.longitude), if (loc.hasAccuracy()) loc.accuracy else 99f, now)) return
        if (arriving || sent.isEmpty() || (!prefs.enabled && Sim.state == Sim.State.IDLE)) return
        // Đang có việc gửi khác: để lần có vị trí kế tiếp
        if (pending.waiting || now - submittedAt < 1500) return
        val g = (if (SelfNav.active) SelfNav.guidance else lastGuide) ?: return
        still.handled()
        if (resend(g)) prefs.log("Đứng yên 20 giây, cập nhật band tại chỗ")
    }

    /** Vẽ lại chỉ dẫn đang có, kèm báo rung nếu có [alert]. @return false nếu lúc này không nên đổi màn hình. */
    private fun resend(g: Guidance, alert: Alert? = null): Boolean {
        // Đang giữ màn hình báo trước chỗ rẽ sau hầm
        if (Stage.TUNNEL in sent && Stage.ALERT !in sent) return false
        val d = g.distanceM
        if (g.maneuver == Maneuver.UNKNOWN || (g.maneuver == Maneuver.ARRIVE && d != null && d <= ARRIVE_SOON_M)) return false
        if (d != null) sentDist = d
        val loc = bestLocation()
        val bearing = travelBearing(loc)
        val near = Stage.ALERT in sent
        submit(alert) { buildAndSend(g, loc, bearing, d != null && d <= MAP_MAX_M, it, near) }
        return true
    }

    /** Quên các mốc đã gửi: chỉ dẫn kế tiếp luôn được vẽ và gửi lại. */
    fun restartSteps() {
        camWatch.reset(); camOnBand = false; camShown = null
        stepKey = null; stepManeuver = null; stepNames = emptyList(); stepDist = null
        sent.clear(); kmBand = null; sentDist = null
        lastSentSig = null; lastSentPx = null
        arriving = false
    }

    private var stepManeuver: String? = null
    private var stepNames: List<String> = emptyList()
    private var stepDist: Int? = null

    private fun namesOverlap(g: Guidance, prev: List<String>): Boolean {
        val now = g.streetNames().map { fold(it) }
        return now.any { a -> prev.any { b -> a.isNotBlank() && b.isNotBlank() && (a.contains(b) || b.contains(a)) } }
    }

    private fun arrivalByName(g: Guidance): Guidance {
        if (g.maneuver != Maneuver.UNKNOWN) return g
        val dest = TripStore.get(prefs)?.destName?.let { fold(it) }?.takeIf { it.length >= 3 } ?: return g
        val text = fold(g.instruction + " " + (g.street ?: ""))
        return if (text.contains(dest) || dest.contains(fold(g.instruction).trim().takeIf { it.length >= 3 } ?: "\u0000"))
            g.copy(maneuver = Maneuver.ARRIVE, street = TripStore.get(prefs)?.destName) else g
    }

    /** Tốc độ hiện tại (m/s) từ GPS đang theo dõi, null nếu không đo được. */
    private fun currentSpeed(): Double? {
        val f = liveFix ?: return null
        val age = (SystemClock.elapsedRealtimeNanos() - f.elapsedRealtimeNanos) / 1e9
        if (age > 6 || !f.hasSpeed()) return null
        return f.speed.toDouble()
    }

    /**
     * Mốc báo trước. Bật "theo tốc độ": khoảng 24 giây trước khi tới ngã rẽ, từ 150 tới 500 m
     * (20 km/h ≈ 150 m, 40 km/h ≈ 250 m, 60 km/h ≈ 400 m). Đứng yên / không đo được: dùng mốc đã chọn.
     */
    private fun alertFor(speed: Double?): Int {
        val base = prefs.alertMeters
        if (!prefs.adaptiveAlert || speed == null || speed < 2.0) return base
        val m = (speed * 24).coerceIn(150.0, 500.0)
        return (Math.round(m / 50.0) * 50).toInt()
    }

    /** Chỉ giữ việc gửi mới nhất: nếu band đang bận, việc cũ chưa làm sẽ bị thay. */
    private val pending = JobBox<Alert> { it.alive() }
    /** Tăng mỗi khi hết dẫn đường: việc gửi thuộc lần trước phải bỏ, kể cả khi đang làm dở. */
    @Volatile private var navGen = 0
    /** Lần dẫn đường của việc đang chạy (chỉ dùng trên luồng [worker]). */
    private var jobGen = 0
    private fun stale() = jobGen != navGen
    /** Mặt đồng hồ gần nhất do chính bộ này gửi. */
    @Volatile private var myFace: String? = null

    /** Luồng gửi đang làm việc. */
    @Volatile private var sending = false

    private fun submit(alert: Alert?, work: (Alert?) -> Unit) {
        submittedAt = SystemClock.elapsedRealtime()
        val gen = navGen
        if (pending.put(alert) { a -> jobGen = gen; if (!stale()) work(a?.takeIf { it === alert || it.alive() }) }) {
            worker.execute {
                sending = true
                try {
                    while (pending.runNext()) Unit
                } finally { sending = false }
            }
        }
    }

    /** Tự dẫn đường tới nơi: đánh dấu để [onNavigationEnded] hiện màn hình đến nơi, không gửi gì thêm. */
    fun markArrived(destName: String?) {
        lastManeuver = Maneuver.ARRIVE
        lastDist = 0
        if (destName != null) lastStreet = destName
        pending.clear()
        arriving = true
    }

    /** Google Maps tắt dẫn đường: trả lại mặt đồng hồ cũ, xóa mặt dẫn đường. */
    fun onNavigationEnded() {
        // Đến nơi? (bước cuối là "đến nơi" và đã ở gần) → hiện màn hình đến nơi vài giây trước khi trả mặt cũ
        val arrived = lastManeuver == Maneuver.ARRIVE && (lastDist ?: 0) <= 250
        val tripDist = travelledM
        val tripMs = if (navStartAt > 0) SystemClock.elapsedRealtime() - navStartAt else 0L
        val destName = TripStore.get(prefs)?.destName ?: lastStreet
        tripMarked = false
        lastManeuver = null; lastDist = null; lastStreet = null
        lastSentSig = null; lastSentPx = null
        stopLiveLocation()
        TurnNotifier.cancelRemind(ctx)
        TripStore.get(prefs)?.let { t ->
            if (t.createdAt == usedTrip) {
                if (arrived) { TripStore.clear(prefs); prefs.log("Đã đến nơi, đã xóa lộ trình chuyến này") }
                else { prefs.tripEndedAt = System.currentTimeMillis(); prefs.log("Hết dẫn đường: giữ lộ trình 3 phút phòng khi Google Maps dẫn đường lại") }
            }
        }
        GoongUsage.tripEnded()
        usedTrip = 0L
        lastAlong = null
        stepKey = null
        stepManeuver = null; stepNames = emptyList(); stepDist = null
        sent.clear(); kmBand = null; sentDist = null
        distKey = null
        lastLogged = null
        lastSample = null
        cache = null
        navGen++
        pending.clear()
        if (Sim.previewOnly) {
            // Chạy thử không gửi lên band: chỉ hiện màn hình đến nơi trong app
            if (arrived) BandShot.set(NavFace.drawArrival(destName, distText(tripDist), durText(tripMs), col = bandColors(), hud = !prefs.sendImage), "Đã đến nơi")
            else BandShot.clear("Hết dẫn đường")
            prefs.log("Chạy thử (không gửi lên band): hết dẫn đường")
            worker.execute { try { if (prefs.lastNavFaceId != null) restoreFace() } finally { navigating = false } }
            return
        }
        // Xét trên luồng gửi, sau khi việc đang làm dở đã xong: lúc bấm dừng có thể ảnh đầu tiên còn đang dựng hoặc đang gửi
        worker.execute { try { endOnBand(arrived, destName, tripDist, tripMs) } finally { navigating = false } }
    }

    private fun endOnBand(arrived: Boolean, destName: String?, tripDist: Double, tripMs: Long) {
        if (prefs.lastNavFaceId == null) return
        if (prefs.syncTip == 0) prefs.syncTip = 1
        // Chừa khoảng nghỉ sau lần gửi trước (gửi dồn dễ làm band ngắt kết nối)
        val wait = lastSendEnd + MIN_GAP_MS - SystemClock.elapsedRealtime()
        if (wait > 0) SystemClock.sleep(wait)
        if (arrived) showArrival(destName, tripDist, tripMs)
        if (restoreFace()) BandShot.clear("Đã trả lại mặt đồng hồ cũ")
    }

    /** Trả lại mặt đồng hồ người dùng đang dùng trước khi dẫn đường. Chạy trên luồng [worker]. */
    private fun restoreFace(): Boolean {
        var r: BandLink.Result<Int>? = null
        for (i in 0..RESTORE_WAITS.size) {
            // Đã bắt đầu chuyến mới và chuyến đó đã gửi mặt của nó: để yên, chuyến mới tự trả khi xong
            if (SelfNav.active && prefs.lastNavFaceId != myFace) return false
            r = await<Int> { done ->
                BandLink.restoreFace(ctx, prefs.deviceMac, prefs.authKey, prefs.userFaceId, NavFace.ID_PREFIX, log = { prefs.log(it) }, done = done)
            }
            if (r is BandLink.Result.Ok || i == RESTORE_WAITS.size) break
            prefs.log("Chưa trả được mặt đồng hồ (${(r as? BandLink.Result.Error)?.message}), thử lại sau ${RESTORE_WAITS[i] / 1000} giây")
            // Có chỉ dẫn mới (dẫn đường lại ngay): nhường, lần kết thúc sau sẽ trả
            val until = SystemClock.elapsedRealtime() + RESTORE_WAITS[i]
            while (SystemClock.elapsedRealtime() < until) {
                if (pending.waiting) return false
                SystemClock.sleep(300)
            }
        }
        if (r is BandLink.Result.Ok) {
            prefs.lastNavFaceId = null
            prefs.log("Hết dẫn đường, đã trả lại mặt đồng hồ cũ")
            return true
        }
        prefs.log("Hết dẫn đường nhưng chưa trả lại được mặt đồng hồ: ${(r as? BandLink.Result.Error)?.message}")
        return false
    }

    // ---------------------------------------------------------------- Dựng màn hình

    /**
     * Dựng màn hình band (336×480).
     * nearTurn = true: bản đồ quanh ngã rẽ; false: bản đồ quanh chỗ mình, lộ trình đi tiếp theo đường đang chạy.
     */
    private fun render(g: Guidance, loc: Location?, bearing: Double?, nearTurn: Boolean, test: Boolean, clock: String? = null, signs: BandSigns? = null, near: Boolean = false): Pair<android.graphics.Bitmap, String> {
        if (!prefs.sendImage || loc == null) {
            return NavFace.drawScreen(null, g, null, clock, bandColors(loc), signs, near, exitDeg(g), prefs.hudStyle, shapeFor(g)) to (if (loc == null && prefs.sendImage) "Không lấy được vị trí: bật Vị trí (GPS) và cấp quyền vị trí cho app" else "HUD (đã tắt ảnh bản đồ)")
        }
        val scene = if (nearTurn) scene(g, loc, bearing, test) else aheadScene(g, loc, bearing)
        val kind = when {
            scene.roads.isEmpty() -> "Không tải được bản đồ (mạng hoặc máy chủ bản đồ bận), xem tab Nhật ký"
            scene.fromTrip && scene.ahead -> "bản đồ quanh mình (theo lộ trình ${TripStore.get(prefs)?.source ?: ""})"
            scene.fromTrip -> "bản đồ ngã rẽ (theo lộ trình ${TripStore.get(prefs)?.source ?: ""})"
            scene.ahead -> if (scene.outgoing.isNullOrEmpty()) "bản đồ quanh mình (không bám được đường)" else "bản đồ quanh mình"
            scene.ring != null -> "bản đồ vòng xoay"
            scene.byName -> "bản đồ ngã rẽ (theo tên đường)"
            scene.snapped -> "bản đồ ngã rẽ (theo hướng đi)"
            else -> "bản đồ ngã rẽ (không khớp được ngã giao)"
        }
        val meDist = if (test) null else g.distanceM?.toDouble()
        // Google Maps không ghi "Sau đó" thì lấy bước kế tiếp từ lộ trình chia sẻ
        val gg = if (g.thenManeuver == null && scene.nextManeuver != null) g.copy(thenManeuver = scene.nextManeuver) else g
        // Có bản đồ thì hình ngã rẽ nằm sẵn trong bản đồ; HUD chỉ hiện khi không có
        val screen = NavFace.drawScreen(scene, gg, meDist, clock, bandColors(loc), signs, near, exitDeg(g), prefs.hudStyle)
        val src = if (scene.roads.isNotEmpty()) " · ${MapTiles.lastSource}" else ""
        return screen to kind + src
    }

    /** Lộ trình và vị trí ngã rẽ của chỉ dẫn [g] (chỉ khi BandGo tự dẫn đường). */
    private fun turnOnTrip(g: Guidance): Pair<TripRoute, Double>? {
        if (!SelfNav.active) return null
        val t = TripStore.get(prefs)?.takeIf { it.createdAt == SelfNav.turnTrip } ?: return null
        // Lấy đúng bước của chỉ dẫn này: lúc ảnh được dựng thì xe có thể đã sang bước sau
        val st = g.stepId?.let { t.steps.getOrNull(it) } ?: return null
        return if (st.maneuver == g.maneuver) t to st.along else null
    }

    /** Hình một ngã rẽ, đọc trên luồng riêng. */
    private class ShapeJob(val trip: Long, val at: Long, val maneuver: String, val job: java.util.concurrent.Future<JunctionShape?>) {
        /** Lúc bị lỗi (mất mạng): lát nữa thử lại. */
        @Volatile var failedAt = 0L
    }
    @Volatile private var shapeJob: ShapeJob? = null
    private val shapeThread = Executors.newSingleThreadExecutor()

    /** Bắt đầu đọc hình ngã rẽ tới từ bản đồ (HUD kiểu sơ đồ), để tới lúc gửi là có sẵn. */
    @Synchronized private fun loadShape(g: Guidance): ShapeJob? {
        if (prefs.sendImage || prefs.hudStyle != HudFace.DIAGRAM || !Junctions.canShape(g.maneuver)) return null
        val (t, m) = turnOnTrip(g) ?: return null
        val at = Math.round(m)
        shapeJob?.let { if (it.trip == t.createdAt && it.at == at && it.maneuver == g.maneuver && (it.failedAt == 0L || SystemClock.elapsedRealtime() - it.failedAt < 20_000)) return it }
        val job = shapeThread.submit(java.util.concurrent.Callable<JunctionShape?> {
            try {
                Junctions.shape(MapTiles.roadsAround(t.pointAt(m), 250), t, m, g.maneuver)
                    ?.also { prefs.log("Ngã rẽ tới có ${it.ways} nhánh, vẽ theo hình thật") }
            } catch (e: Exception) {
                shapeJob?.let { if (it.trip == t.createdAt && it.at == at) it.failedAt = SystemClock.elapsedRealtime() }
                prefs.log("Không đọc được hình ngã rẽ, dùng hình mẫu: ${e.message}")
                null
            }
        })
        return ShapeJob(t.createdAt, at, g.maneuver, job).also { shapeJob = it }
    }

    /** Hình ngã rẽ tới. Bản đồ tải chưa xong thì chờ thêm rất ngắn rồi dùng hình mẫu, không giữ chân lần báo rẽ. */
    private fun shapeFor(g: Guidance): JunctionShape? = try {
        loadShape(g)?.job?.get(800, java.util.concurrent.TimeUnit.MILLISECONDS)
    } catch (e: Exception) { null }

    /** Hướng ra so với lúc vào, đo trên lộ trình (chỉ khi BandGo tự dẫn đường): vòng xoay, và chỗ rẽ có góc khác thường. */
    private fun exitDeg(g: Guidance): Double? {
        val (t, m) = turnOnTrip(g) ?: return null
        if (g.maneuver != Maneuver.ROUNDABOUT) return Junctions.turnDeg(t, m, g.maneuver)
        val from = Geo.bearing(t.pointAt(m - 50), t.pointAt(m - 10))
        return Geo.normalize(Geo.bearing(t.pointAt(m), t.pointAt(m + 130)) - from)
    }

    private fun aheadScene(g: Guidance, loc: Location, bearing: Double?): TurnScene {
        val here = LatLon(loc.latitude, loc.longitude)
        val roads = try {
            MapTiles.roadsAround(here, 420)
        } catch (e: Exception) {
            prefs.log("Không tải được bản đồ: ${e.message}")
            emptyList()
        }
        onTrip(loc)?.let { (t, pos) ->
            val ahead = t.slice(pos.along, pos.along + 520)
            return TurnScene(pos.point, t.headingAt(pos.along + 15), roads, emptyList(), ahead, snapped = true, ahead = true, fromTrip = true, dest = t.dest)
        }
        // Đứng yên (chưa có hướng): không đoán bừa hướng đi, chỉ hiện bản đồ quanh mình
        if (bearing == null) return TurnScene(here, 0.0, roads, emptyList(), null, snapped = false, ahead = true)
        return TurnPlanner.ahead(roads, here, bearing)
    }

    private fun clockNow(): String = java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date())

    /** Dựng mặt đồng hồ thử (rẽ phải 300 m tại vị trí hiện tại, sau đó rẽ trái). */
    fun testFace(done: (ByteArray?, android.graphics.Bitmap?, String) -> Unit) {
        worker.execute {
            try {
                val (screen, kind) = demoScreen(Maneuver.RIGHT, far = false, clock = null)   // giờ do band tự vẽ, ảnh có sẵn giờ thì bị đè chữ
                val face = NavFace.build(ctx, screen, NavFace.newId(), prefs.compactImage, bandColors())
                done(face, screen, "Mặt đồng hồ ${face.size / 1024} KB, $kind")
            } catch (e: Exception) {
                done(null, null, "Lỗi: ${e.message}")
            }
        }
    }

    /**
     * Ảnh xem trước trong app (không gửi), dùng một khu phố mẫu vẽ sẵn nên không cần mạng / GPS.
     * maneuver = null: còn 300 m tới ngã rẽ phải; "far": còn xa; "arrive": đến nơi; còn lại: mã Maneuver.
     */
    fun previewScreen(maneuver: String?, done: (android.graphics.Bitmap?, String) -> Unit) {
        worker.execute {
            try {
                if (maneuver == "arrive") {
                    done(NavFace.drawArrival(TripStore.get(prefs)?.destName ?: "Hồ Con Rùa", "3,7km", "12 phút", clockNow(), bandColors(), hud = !prefs.sendImage), "Màn hình đến nơi (số liệu mẫu)")
                    return@execute
                }
                WAYS[maneuver]?.let { (m, street, s) ->
                    val g = Guidance(m, 150, "150m", street, NavFace.label(m), null, null, "12 phút · 3,7km · Đến 13:51")
                    done(NavFace.drawScreen(null, g, null, clockNow(), bandColors(), demoSigns(false), near = true, exitDeg = s.turnDeg, hudStyle = prefs.hudStyle, shape = s), "Ngã ${s.ways} nhánh (hình mẫu)")
                    return@execute
                }
                val far = maneuver == "far"
                val (screen, kind) = demoScreen(if (maneuver == null || far) Maneuver.RIGHT else maneuver, far)
                done(screen, kind)
            } catch (e: Exception) {
                done(null, "Lỗi: ${e.message}")
            }
        }
    }

    private fun demoSigns(cam: Boolean) = BandSigns(if (prefs.showSpeed) SpeedLimit(50, false) else null, cam && prefs.showCam)
        .takeIf { it.limit != null || it.cam }

    /** Khu phố mẫu: đường đang đi hướng lên, ngã rẽ ở giữa, vài con phố xung quanh (xoay lệch cho tự nhiên). */
    private fun demoScreen(m: String, far: Boolean, clock: String? = clockNow()): Pair<android.graphics.Bitmap, String> {
        val c = LatLon(10.7800, 106.7000)
        val k = Math.cos(Math.toRadians(c.lat))
        fun pt(dx: Double, dy: Double) = LatLon(c.lat + dy / 111_320.0, c.lon + dx / (111_320.0 * k))
        fun dir(deg: Double, len: Double) = pt(len * Math.sin(Math.toRadians(deg)), len * Math.cos(Math.toRadians(deg)))
        fun road(rank: Int, name: String?, vararg p: LatLon) = Road(LongArray(p.size) { it.toLong() }, p.toList(), rank, name)
        val angle = Maneuver.angle(m) ?: 90.0
        val roads = ArrayList<Road>()
        roads += road(1, "Nguyễn Đình Chiểu", pt(0.0, -700.0), pt(0.0, 700.0))
        roads += road(0, "Hai Bà Trưng", pt(-700.0, 30.0), pt(700.0, -30.0))
        if (Math.abs(angle) != 90.0 && Math.abs(angle) != 0.0 && Math.abs(angle) != 180.0) roads += road(1, "Hai Bà Trưng", dir(angle + 180, 600.0), dir(angle, 700.0))
        // phố nhỏ song song, khoảng cách không đều
        for ((x, r) in listOf(-430.0 to 2, -190.0 to 2, 160.0 to 2, 380.0 to 1, 560.0 to 2)) roads += road(r, null, pt(x - 40, -700.0), pt(x + 40, 700.0))
        for ((y, r) in listOf(-470.0 to 2, -250.0 to 1, 210.0 to 2, 430.0 to 2)) roads += road(r, null, pt(-700.0, y + 25), pt(700.0, y - 25))
        val eta = "12 phút · 3,7km · Đến " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date(System.currentTimeMillis() + 12 * 60_000L))
        if (far) {
            val g = Guidance(Maneuver.STRAIGHT, 1200, "1,2km", "Nguyễn Đình Chiểu", "Đi tiếp", null, null, eta)
            val scene = TurnScene(pt(0.0, -150.0), 0.0, roads, emptyList(), listOf(pt(0.0, -150.0), pt(0.0, 700.0)), snapped = true, ahead = true, fromTrip = true)
            return NavFace.drawScreen(scene.takeIf { prefs.sendImage }, g, null, clock, bandColors(), demoSigns(true), hudStyle = prefs.hudStyle) to "Còn xa (khu phố mẫu)"
        }
        val street = if (m == Maneuver.ARRIVE) "Hồ Con Rùa" else "Hai Bà Trưng"
        val then = if (m == Maneuver.RIGHT) Maneuver.LEFT else null
        val g = Guidance(m, 300, "300m", street, NavFace.label(m), then, then?.let { "rẽ trái vào Lý Tự Trọng" }, eta, thenStreet = then?.let { "Lý Tự Trọng" })
        val incoming = listOf(pt(0.0, -300.0), pt(0.0, 0.0))
        val outgoing = when (m) {
            Maneuver.ARRIVE -> null
            Maneuver.UTURN -> listOf(pt(0.0, 0.0), pt(12.0, 8.0), pt(14.0, -400.0))
            else -> listOf(pt(0.0, 0.0), dir(angle, 450.0))
        }
        val scene = TurnScene(
            pt(0.0, 0.0), 0.0, roads, incoming, outgoing, snapped = true, me = pt(0.0, -300.0), fromTrip = true,
            dest = if (m == Maneuver.ARRIVE) pt(0.0, 0.0) else null, nextManeuver = then,
        )
        return NavFace.drawScreen(scene.takeIf { prefs.sendImage }, g, 300.0, clock, bandColors(), demoSigns(false), near = true, hudStyle = prefs.hudStyle) to "${NavFace.label(m)} (khu phố mẫu)"
    }

    private val STOPPED = "Đã dừng dẫn đường, bỏ ảnh đang chờ gửi"

    /**
     * Ghi nhớ trước khi gửi rằng band có thể sắp hiện mặt dẫn đường: nếu mất kết nối ngay sau khi band
     * đã đổi mặt thì app vẫn biết phải trả mặt cũ.
     */
    private fun markSending() {
        if (prefs.lastNavFaceId == null) { prefs.lastNavFaceId = "?"; myFace = "?" }
    }

    /** Một lần báo rung: nhịp rung riêng của band, hoặc thông báo điện thoại để Mi Fitness chuyển lên band. */
    private class Alert(val pattern: LongArray, val alive: () -> Boolean, val notify: () -> Unit)

    private fun turnAlert(g: Guidance) = Alert(BandBuzz.turn(prefs.turnPulses), { stepKey == g.key }) { TurnNotifier.show(ctx, g) }

    /** Báo rung mà không gửi ảnh (chạy trên luồng [worker]). */
    private fun alertAlone(a: Alert) {
        if (!prefs.directBuzz) { a.notify(); return }
        val gap = SystemClock.elapsedRealtime() - lastSendEnd
        if (gap < MIN_GAP_MS) SystemClock.sleep(MIN_GAP_MS - gap)
        if (arriving || stale()) return
        val r = await<Unit> { done -> BandLink.buzz(ctx, prefs.deviceMac, prefs.authKey, a.pattern, last = false, log = { prefs.log(it) }, done = done) }
        lastSendEnd = SystemClock.elapsedRealtime()
        if (BandBuzz.needStop) stopBuzz()
        else if (r is BandLink.Result.Error) buzzFailed(a)
    }

    /** Mất kết nối lúc band đang rung: nối lại để bảo dừng, không thì band rung tới khi tự hết giờ. */
    private fun stopBuzz() {
        for (i in 1..3) {
            if (!BandBuzz.needStop) return
            prefs.log("Mất kết nối lúc band đang rung, nối lại để dừng (lần $i/3)")
            SystemClock.sleep(1000)
            await<Unit> { done -> BandLink.buzz(ctx, prefs.deviceMac, prefs.authKey, null, last = false, log = { prefs.log(it) }, done = done) }
            lastSendEnd = SystemClock.elapsedRealtime()
        }
    }

    /** Không bảo band rung được: dùng thông báo để khỏi mất lần báo này. */
    private fun buzzFailed(a: Alert) {
        prefs.log("Không gửi được lệnh rung, báo bằng thông báo")
        a.notify()
    }

    private fun buildAndSend(g: Guidance, loc0: Location?, bearing: Double?, nearTurn: Boolean, alert: Alert?, near: Boolean = false) {
        val vibrate = alert != null
        // Còn phải bảo band rung trong lúc gửi mặt đồng hồ (null: không cần, hoặc đã rung)
        var buzz = alert?.takeIf { prefs.directBuzz }
        if (prefs.deviceMac.isBlank() || prefs.authKey.isBlank()) {
            prefs.log("Chưa chọn band hoặc chưa có auth key, bỏ qua")
            return
        }
        // Vị trí còn kém (vừa bật GPS): chờ GPS chính xác hơn tối đa 6 giây
        var loc = loc0
        var waited = 0
        while ((loc == null || !loc.hasAccuracy() || loc.accuracy > 60f) && waited < 6000 && !stale() && prefs.sendImage) {
            SystemClock.sleep(500); waited += 500
            val f = liveFix
            if (f != null && f.hasAccuracy() && f.accuracy <= 60f) loc = f
        }
        if (stale()) { prefs.log(STOPPED); return }
        val face = try {
            val signs = bandSigns()
            val (screen, kind) = render(g, loc, bearing, nearTurn, test = false, signs = signs, near = near)
            camOnBand = signs?.cam == true
            camShown = signs?.camM
            // Bỏ qua nếu màn hình gần như y hệt lần vừa gửi (cùng chữ trên banner, khác < 1,5% điểm ảnh)
            val px = IntArray(screen.width * screen.height)
            screen.getPixels(px, 0, screen.width, 0, 0, screen.width, screen.height)
            val sig = listOf(g.maneuver, g.distanceText, g.street, g.thenManeuver, g.thenStreet, g.eta, signs?.limit, signs?.cam, signs?.camM).joinToString("|")
            val prevPx = lastSentPx
            if (!vibrate && sig == lastSentSig && prevPx != null && prevPx.size == px.size && prefs.lastNavFaceId != null) {
                var diff = 0
                for (i in px.indices) if (px[i] != prevPx[i]) diff++
                if (diff < px.size * 0.015) {
                    screen.recycle()
                    prefs.log("Màn hình gần như không đổi (${"%.1f".format(java.util.Locale.ROOT, diff * 100.0 / px.size)}% điểm ảnh), bỏ qua lần gửi")
                    return
                }
            }
            // Chạy thử, tắt "Gửi lên band": chỉ hiện ảnh trong app, không kết nối band, không rung
            if (Sim.previewOnly) {
                val shown = "${NavFace.label(g.maneuver)} ${g.distanceText ?: ""} ${g.street ?: ""}".trim()
                BandShot.set(screen.copy(Bitmap.Config.ARGB_8888, false), shown)
                lastSentSig = sig; lastSentPx = px
                screen.recycle()
                prefs.log("Chạy thử (không gửi lên band): $shown · $kind")
                return
            }
            pendingSig = sig; pendingPx = px
            pendingShot = screen.copy(Bitmap.Config.ARGB_8888, false)
            val bytes = NavFace.build(ctx, screen, NavFace.newId(), prefs.compactImage, bandColors(loc))
            screen.recycle()
            prefs.log("Mặt đồng hồ ${bytes.size / 1024} KB, $kind · ${describe(loc)}")
            bytes
        } catch (e: Exception) {
            prefs.log("Không dựng được mặt đồng hồ: ${e.message}")
            if (!Sim.previewOnly) alert?.let { alertAlone(it) }
            return
        }
        if (stale()) { prefs.log(STOPPED); return }
        if (buzz == null) alert?.notify?.invoke()
        var r: BandLink.Result<BandLink.FaceResult>? = null
        for (attempt in 1..3) {
            // Band vừa nhận và chuyển mặt xong cần vài giây; kết nối dồn ngay sẽ hay bị ngắt
            val gap = SystemClock.elapsedRealtime() - lastSendEnd
            if (gap < MIN_GAP_MS) SystemClock.sleep(MIN_GAP_MS - gap)
            if (arriving) { prefs.log("Có chỉ dẫn mới hơn, bỏ lần gửi này: đã đến nơi"); return }
            if (stale()) { prefs.log(STOPPED); return }
            markSending()
            r = await { done ->
                BandLink.sendNavFace(ctx, prefs.deviceMac, prefs.authKey, face, NavFace.ID_PREFIX,
                    log = { prefs.log(it) }, progress = {}, done = done, buzz = buzz?.pattern, onBuzz = { buzz = null })
            }
            lastSendEnd = SystemClock.elapsedRealtime()
            if (BandBuzz.needStop) stopBuzz()
            if (r is BandLink.Result.Ok) break
            // Đã có chỉ dẫn mới hơn chờ gửi thì bỏ lần này, gửi cái mới
            if (pending.waiting) { prefs.log("Có chỉ dẫn mới hơn, bỏ lần gửi lỗi này"); buzz?.let { buzzFailed(it) }; return }
            if (attempt < 3) {
                val wait = if (attempt == 1) 3000L else 5000L
                prefs.log("Gửi lỗi, thử lại sau ${wait / 1000} giây (lần ${attempt + 1}/3)…")
                SystemClock.sleep(wait)
            }
        }
        when (val res = r) {
            is BandLink.Result.Ok -> {
                lastSentSig = pendingSig; lastSentPx = pendingPx
                prefs.lastNavFaceId = res.value.installedId; myFace = res.value.installedId
                val prev = res.value.previousActive
                if (prev != null && !prev.startsWith(NavFace.ID_PREFIX)) prefs.userFaceId = prev
                val shown = "${NavFace.label(g.maneuver)} ${g.distanceText ?: ""} ${g.street ?: ""}".trim()
                prefs.log("Đã hiện lên band: $shown")
                pendingShot?.let { BandShot.set(it, shown) }
                pendingShot = null
            }
            is BandLink.Result.Error -> prefs.log("Không gửi được lên band: ${res.message}")
            null -> {}
        }
        buzz?.let { buzzFailed(it) }
    }

    /** Gửi màn hình "Đã đến nơi", giữ khoảng 12 giây (chạy trên luồng worker). */
    private fun showArrival(destName: String?, distM: Double, durMs: Long) {
        try {
            val col = bandColors()
            val screen = NavFace.drawArrival(destName, distText(distM), durText(durMs), col = col, hud = !prefs.sendImage)
            val face = NavFace.build(ctx, screen, NavFace.newId(), prefs.compactImage, col)
            screen.recycle()
            markSending()
            val r = await<BandLink.FaceResult> { done ->
                BandLink.sendNavFace(ctx, prefs.deviceMac, prefs.authKey, face, NavFace.ID_PREFIX,
                    log = { prefs.log(it) }, progress = {}, done = done)
            }
            if (r is BandLink.Result.Ok) {
                prefs.lastNavFaceId = r.value.installedId; myFace = r.value.installedId
                prefs.log("Đã hiện màn hình đến nơi: ${distText(distM) ?: "?"}, ${durText(durMs) ?: "?"}")
                SystemClock.sleep(12_000)
            } else prefs.log("Không hiện được màn hình đến nơi: ${(r as? BandLink.Result.Error)?.message ?: "band không trả lời"}")
        } catch (e: Exception) {
            prefs.log("Không hiện được màn hình đến nơi: ${e.message}")
        }
    }

    private fun distText(m: Double): String? = when {
        m < 50 -> null
        m < 1000 -> "${(Math.round(m / 10) * 10)}m"
        else -> "%.1fkm".format(java.util.Locale.ROOT, m / 1000).replace('.', ',')
    }

    private fun durText(ms: Long): String? {
        val min = Math.round(ms / 60_000.0).toInt()
        return when {
            ms < 30_000 -> null
            min < 60 -> "${min.coerceAtLeast(1)} phút"
            else -> "${min / 60} giờ ${min % 60} phút"
        }
    }

    /** Chờ kết quả một thao tác BandLink (chạy trên luồng worker). */
    private fun <T> await(block: ((BandLink.Result<T>) -> Unit) -> Unit): BandLink.Result<T> {
        val latch = java.util.concurrent.CountDownLatch(1)
        var out: BandLink.Result<T> = BandLink.Result.Error("Quá thời gian chờ band")
        block { out = it; latch.countDown() }
        latch.await(60, java.util.concurrent.TimeUnit.SECONDS)
        return out
    }

    // ---------------------------------------------------------------- Tải sẵn bản đồ

    private class RoadCache(val key: String, val center: LatLon, val roads: List<Road>)
    @Volatile private var cache: RoadCache? = null
    @Volatile private var prefetchKey: String? = null
    private val net = Executors.newSingleThreadExecutor()

    /** Khi còn xa ngã rẽ, tải trước đường quanh chỗ rẽ để tới lúc gửi khỏi phải chờ mạng. */
    private fun prefetch(g: Guidance, d: Int) {
        if (!prefs.sendImage || prefetchKey == g.key) return
        val loc = bestLocation() ?: return
        val bearing = travelBearing(loc) ?: return
        prefetchKey = g.key
        val center = Geo.destination(LatLon(loc.latitude, loc.longitude), bearing, d.toDouble())
        net.execute {
            try {
                val roads = MapTiles.roadsAround(center, 480)
                cache = RoadCache(g.key, center, roads)
                prefs.log("Đã tải sẵn bản đồ cho ngã rẽ tới (${roads.size} đoạn đường, ${MapTiles.lastSource})")
            } catch (e: Exception) {
                prefetchKey = null
                prefs.log("Tải sẵn bản đồ lỗi: ${e.message}")
            }
        }
    }

    private fun scene(g: Guidance, loc: Location?, bearing: Double?, test: Boolean): TurnScene {
        if (loc == null) {
            return TurnPlanner.plan(emptyList(), LatLon(0.0, 0.0), null, g.maneuver)
        }
        val here = LatLon(loc.latitude, loc.longitude)
        val d = if (test) null else g.distanceM?.toDouble()
        val exitNo = Regex("""Lối ra (\d+)""").find(g.street.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        // Tải đường quanh mình đủ rộng để chứa ngã rẽ (ô bản đồ đã lưu trong máy nên lần sau nhanh)
        val radius = ((d ?: 0.0) + 320).toInt().coerceIn(450, 1100)
        val roads = try {
            MapTiles.roadsAround(here, radius)
        } catch (e: Exception) {
            prefs.log("Không tải được bản đồ: ${e.message}")
            emptyList()
        }
        // 0. Theo lộ trình chia sẻ từ Google Maps: ngã rẽ nằm ngay trên lộ trình
        if (!test && d != null) {
            tripScene(g, loc, d, roads)?.let { return it }
        }
        // 1. Theo tên đường Google Maps báo (đúng cả khi đứng yên)
        if (!test) {
            TurnPlanner.planByName(roads, here, d, g.maneuver, g.streetNames(), exitNo)?.let { return it }
        }
        // 2. Theo hướng đi + khoảng cách
        if (bearing != null || test) {
            val estimate = if (bearing != null && d != null) Geo.destination(here, bearing, d) else here
            return TurnPlanner.plan(roads, estimate, bearing, g.maneuver, exitNo)
        }
        // 3. Không biết hướng, không khớp tên: bản đồ quanh mình (bắc lên trên), không đoán bừa ngã rẽ
        prefs.log("Không khớp được tên đường '${g.street ?: ""}' trên bản đồ và chưa có hướng đi")
        return TurnScene(here, 0.0, roads, emptyList(), null, snapped = false, ahead = true)
    }

    // ---------------------------------------------------------------- Bước cuối, thống kê chuyến, lần gửi trước

    @Volatile private var lastManeuver: String? = null
    @Volatile private var lastDist: Int? = null
    @Volatile private var lastStreet: String? = null
    @Volatile private var lastSentSig: String? = null
    @Volatile private var lastSentPx: IntArray? = null
    private var pendingSig: String? = null
    private var pendingPx: IntArray? = null
    private var pendingShot: Bitmap? = null
    @Volatile private var navStartAt = 0L
    @Volatile private var travelledM = 0.0
    private var lastTrack: Location? = null

    /** Cộng dồn quãng đường đã đi từ các điểm GPS tốt. */
    private fun track(loc: Location) {
        if (!loc.hasAccuracy() || loc.accuracy > 30f) return
        val prev = lastTrack
        if (prev == null) { lastTrack = loc; return }
        val d = loc.distanceTo(prev)
        if (d >= 8f) { travelledM += d; lastTrack = loc }
    }

    // ---------------------------------------------------------------- Lộ trình chia sẻ

    /**
     * Cảnh ngã rẽ theo lộ trình chia sẻ. Kiểm tra chỗ rẽ trên lộ trình có đúng đường Google Maps báo không
     * (theo tên đường OpenStreetMap quanh đó). Sai thì tính lại lộ trình một lần; vẫn sai thì trả null
     * để dùng cách tìm ngã rẽ theo tên đường.
     */
    private fun tripScene(g: Guidance, loc: Location, d: Double, roads: List<Road>): TurnScene? {
        for (round in 0..1) {
            val (t, pos) = onTrip(loc) ?: return null
            // Tự dẫn đường: ngã rẽ lấy thẳng từ lộ trình, không cần đối chiếu với Google Maps
            if (SelfNav.active) {
                // Vừa đổi lộ trình mà chưa có chỉ dẫn mới: tính theo số mét còn lại, không lấy vị trí của lộ trình cũ
                val at = SelfNav.turnAlong?.takeIf { SelfNav.turnTrip == t.createdAt } ?: (pos.along + d)
                // Sát hoặc vừa qua chỗ rẽ: vẫn vẽ theo lộ trình, không đi hỏi lại đường
                val turn = maxOf(at, pos.along + 5).coerceAtMost(t.length)
                val incoming = t.slice(pos.along, turn)
                if (incoming.size < 2) return null
                return TurnScene(
                    t.pointAt(turn), t.headingAt(turn - 20), roads, incoming, t.slice(turn, turn + 900.0),
                    snapped = true, me = pos.point, fromTrip = true, dest = t.dest,
                    nextManeuver = if (g.maneuver == Maneuver.ROUNDABOUT || g.maneuver == Maneuver.ARRIVE) null
                        else g.thenManeuver ?: t.nextManeuver(turn + 15),
                )
            }
            var turn = t.findTurn(pos.along, d, g.maneuver)
            val check = streetMatch(g, t, turn, roads)
            if (check.ok == false) {
                // Lộ trình có thể vẫn đúng, chỉ số mét / chỗ rẽ lệch: lấy ngã rẽ theo tên đường, nếu nó nằm trên lộ trình thì dùng
                val byName = TurnPlanner.planByName(roads, LatLon(loc.latitude, loc.longitude), d, g.maneuver, g.streetNames(), null)
                val onRoute = byName?.let { t.locate(it.junction, pos.along) }?.takeIf { it.off < 35 && it.along > pos.along }
                if (onRoute != null) {
                    turn = onRoute.along
                    prefs.log("Chỗ rẽ vào ${g.streetNames().firstOrNull() ?: "?"} nằm trên lộ trình (cách ${(turn - pos.along).toInt()}m)")
                } else {
                    prefs.log("Lộ trình không đi vào ${g.streetNames().joinToString(" / ")}; quanh đó có: ${check.seen.take(4).joinToString(", ").ifBlank { "không rõ tên" }}")
                    if (round == 0 && rerouteNow(loc, "lộ trình không đi vào ${g.streetNames().firstOrNull() ?: "đường Google chỉ"}")) continue
                    // Vẫn không khớp: vẫn vẽ theo lộ trình (đủ màu) thay vì đoán, nhưng báo trong nhật ký
                    prefs.log("Vẫn khác Google Maps, tạm vẽ theo lộ trình hiện có")
                }
            }
            // Hướng rẽ của lộ trình phải cùng chiều Google Maps báo (trái/phải)
            if (!directionOk(g.maneuver, t, turn)) {
                val rel = t.turnAngle(turn).toInt()
                prefs.log("Lộ trình rẽ ${if (rel > 0) "phải" else "trái"} ${Math.abs(rel)}° nhưng Google báo ${NavFace.label(g.maneuver).lowercase()}")
                if (round == 0 && rerouteNow(loc, "hướng rẽ khác Google Maps")) continue
                // Vẫn khác: đoạn tới ngã rẽ theo lộ trình, đoạn sau rẽ theo đúng hướng Google (tìm theo tên đường)
                val byName = TurnPlanner.planByName(roads, LatLon(loc.latitude, loc.longitude), d, g.maneuver, g.streetNames(), null, outLen = 600.0)
                if (byName != null) {
                    val at = t.locate(byName.junction, pos.along).takeIf { it.off < 40 && it.along > pos.along }
                    prefs.log("Vẽ hướng rẽ theo Google Maps")
                    // Đoạn sau rẽ: nếu nhập lại lộ trình thì vẽ tiếp theo lộ trình cho đủ màu
                    val out = byName.outgoing?.let { o ->
                        val back = o.withIndex().firstOrNull { (i, p) -> i > 0 && t.locate(p, pos.along).let { it.off < 25 && it.along > (at?.along ?: pos.along) } }
                        if (back != null) o.take(back.index + 1) + t.slice(t.locate(back.value, pos.along).along, t.locate(back.value, pos.along).along + 700.0)
                        else o
                    }
                    return if (at != null) TurnScene(
                        byName.junction, t.headingAt(at.along - 20), roads, t.slice(pos.along, at.along) + byName.junction,
                        out, snapped = true, me = pos.point, fromTrip = true, dest = t.dest,
                    ) else TurnScene(
                        byName.junction, byName.viewBearing, roads, byName.incoming, out, byName.snapped,
                        byName = true, me = byName.me, dest = t.dest,
                    )
                }
            }
            val incoming = t.slice(pos.along, turn)
            if (incoming.size < 2) return null
            return TurnScene(
                t.pointAt(turn), t.headingAt(turn - 20), roads, incoming, t.slice(turn, turn + 900.0),
                snapped = true, me = pos.point, fromTrip = true, dest = t.dest,
                nextManeuver = if (g.maneuver == Maneuver.ROUNDABOUT || g.maneuver == Maneuver.ARRIVE) null
                    else t.nextManeuver(turn + 15),
            )
        }
        return null
    }

    private class Match(val ok: Boolean?, val seen: List<String>)

    /** Lộ trình rẽ cùng chiều với chỉ dẫn (trái/phải/quay đầu). Đi thẳng, nhập làn, vòng xoay, đến nơi: không xét. */
    private fun directionOk(maneuver: String, t: TripRoute, turn: Double): Boolean {
        val want = Maneuver.angle(maneuver) ?: return true
        if (maneuver == Maneuver.ROUNDABOUT || Math.abs(want) < 30) return true
        // Xét cả góc gắt tại chỗ rẽ lẫn góc đổi hướng chung (từ 40 m trước tới 80 m sau),
        // để nhánh rẽ thoai thoải (lên cầu, vào đường song hành) vẫn được tính là rẽ.
        // So hướng đi TRƯỚC chỗ rẽ (60 m → 10 m trước) với hướng SAU chỗ rẽ (15 m → 80 m sau).
        // Không xét góc tại một điểm: khúc gấp nhỏ trên nét đường dễ đánh lừa.
        val before = Geo.bearing(t.pointAt(turn - 60), t.pointAt(turn - 10))
        val after = Geo.bearing(t.pointAt(turn + 15), t.pointAt(turn + 80))
        val rel = Geo.normalize(after - before)
        if (Math.abs(want) >= 170) return Math.abs(rel) >= 100
        return rel * want > 0 && Math.abs(rel) >= 25
    }

    /**
     * Lộ trình có đi vào đường Google Maps báo không: xét đoạn lộ trình từ trước chỗ rẽ 80 m tới sau 150 m,
     * có điểm nào nằm trên (≤ 30 m) một đường trùng tên không.
     * ok = null: không kiểm tra được (đi thẳng/đến nơi/vòng xoay, không có tên, hoặc OSM quanh đó không ghi tên).
     */
    private fun streetMatch(g: Guidance, t: TripRoute, turn: Double, roads: List<Road>): Match {
        if (g.maneuver in setOf(Maneuver.STRAIGHT, Maneuver.ARRIVE, Maneuver.UNKNOWN, Maneuver.ROUNDABOUT)) return Match(null, emptyList())
        val want = g.streetNames().map { norm(it) }.filter { it.length >= 2 }
        if (want.isEmpty() || roads.isEmpty()) return Match(null, emptyList())
        val named = roads.filter { it.name != null }
        val seen = LinkedHashSet<String>()
        var m = turn - 80
        while (m <= turn + 150) {
            val p = t.pointAt(m)
            for (r in named) {
                if (distToLine(p, r.points) > 30) continue
                val n = norm(r.name!!)
                if (want.any { w -> n.contains(w) || w.contains(n) }) return Match(true, emptyList())
                seen += r.name
            }
            m += 10
        }
        return Match(if (seen.isEmpty()) null else false, seen.toList())
    }

    private fun norm(s: String) = fold(s).replace(Regex("^(duong|pho|d\\.|dg\\.?)\\s+"), "").trim()

    private fun distToLine(p: LatLon, pts: List<LatLon>): Double {
        var best = Double.MAX_VALUE
        for (i in 0 until pts.size - 1) {
            val (ax, ay) = Geo.toLocal(p, pts[i]); val (bx, by) = Geo.toLocal(p, pts[i + 1])
            val dx = bx - ax; val dy = by - ay; val l2 = dx * dx + dy * dy
            val t = if (l2 < 1e-6) 0.0 else ((-ax * dx - ay * dy) / l2).coerceIn(0.0, 1.0)
            best = minOf(best, Math.hypot(ax + dx * t, ay + dy * t))
        }
        return best
    }

    /** Tính lại lộ trình từ vị trí hiện tại (giới hạn mỗi 45 giây). @return true nếu đã có lộ trình mới. */
    private fun rerouteNow(loc: Location, why: String): Boolean {
        val t = TripStore.get(prefs) ?: return false
        val now = SystemClock.elapsedRealtime()
        if (now - lastReroute < 45_000) return false
        lastReroute = now
        prefs.log("Tính lại lộ trình: $why")
        val here = LatLon(loc.latitude, loc.longitude)
        val passed = lastAlong ?: 0.0
        val via = t.via.filter { t.locate(it).along > passed + 30 }
        val r = try { Router.route(here, t.dest, via, t.vehicle, prefs.routeKeys) { prefs.log(it) } } catch (e: Exception) {
            prefs.log("Không tính lại được lộ trình: ${e.message}"); return false
        }
        val nt = TripRoute.of(r, t.dest, t.destName, via, t.vehicle)
        TripStore.set(prefs, nt)
        lastAlong = null; lastAlongTrip = nt.createdAt
        prefs.log("Đã tính lại lộ trình: ${TripStore.describe(nt)}")
        net.execute { TripStore.prefetchMap(prefs, nt) }
        return true
    }

    @Volatile private var lastAlong: Double? = null
    @Volatile private var lastAlongTrip = 0L
    @Volatile private var lastReroute = 0L
    /** Lộ trình đã dùng trong lần dẫn đường này (để xóa khi dẫn đường xong). */
    @Volatile private var usedTrip = 0L

    /** Vị trí của mình trên lộ trình chia sẻ; lệch xa thì tính lại lộ trình. null nếu không có lộ trình hoặc đang lệch. */
    private fun onTrip(loc: Location): Pair<TripRoute, TripRoute.Pos>? {
        var t = TripStore.get(prefs) ?: return null
        if (t.createdAt != lastAlongTrip) { lastAlong = null; lastAlongTrip = t.createdAt }
        val here = LatLon(loc.latitude, loc.longitude)
        val acc = if (loc.hasAccuracy()) loc.accuracy else 50f
        val limit = if (acc <= 30f) 60.0 else 90.0
        var pos = t.locate(here, lastAlong)
        // Tự dẫn đường: NavService lo tính lại lộ trình
        if (pos.off > limit && SelfNav.active) return null
        if (pos.off > limit) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastReroute < 45_000) return null
            lastReroute = now
            prefs.log("Lệch lộ trình ${pos.off.toInt()}m, tính lại…")
            val passed = lastAlong ?: 0.0
            val via = t.via.filter { t.locate(it).along > passed + 30 }
            val r = try {
                Router.route(here, t.dest, via, t.vehicle, prefs.routeKeys) { prefs.log(it) }
            } catch (e: Exception) {
                prefs.log("Không tính lại được lộ trình: ${e.message}")
                return null
            }
            t = TripRoute.of(r, t.dest, t.destName, via, t.vehicle)
            TripStore.set(prefs, t)
            lastAlong = null; lastAlongTrip = t.createdAt
            pos = t.locate(here)
            prefs.log("Đã tính lại lộ trình: ${TripStore.describe(t)}")
            val nt = t
            net.execute { TripStore.prefetchMap(prefs, nt) }
            if (pos.off > limit) return null
        }
        lastAlong = pos.along
        usedTrip = t.createdAt
        return t to pos
    }

    private fun rememberLocation() {
        val l = bestLocation() ?: return
        val prev = lastSample
        if (prev == null || l.distanceTo(prev) > 15f) lastSample = l
    }

    private fun travelBearing(loc: Location?): Double? {
        if (loc == null) return null
        if (loc.hasBearing() && loc.hasSpeed() && loc.speed > 1.0f) return loc.bearing.toDouble()
        val prev = lastSample ?: return null
        if (prev.distanceTo(loc) < 15f) return null
        return prev.bearingTo(loc).toDouble().let { Geo.norm360(it) }
    }

    /**
     * Vị trí mới nhất trong máy. Google Maps đang dẫn đường nên GPS luôn mới,
     * app này chỉ đọc lại, không tự bật GPS (đỡ tốn pin).
     */
    fun bestLocation(maxAgeMs: Long = 120_000): Location? {
        if (Sim.inner) return Sim.fix
        val fine = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val candidates = ArrayList<Location>()
        liveFix?.let { candidates.add(it) }
        val providers = ArrayList<String>()
        providers.add(LocationManager.GPS_PROVIDER)
        if (Build.VERSION.SDK_INT >= 31) providers.add(LocationManager.FUSED_PROVIDER)
        providers.add(LocationManager.NETWORK_PROVIDER)
        providers.add(LocationManager.PASSIVE_PROVIDER)
        for (p in providers) {
            try {
                lm.getLastKnownLocation(p)?.let { candidates.add(it) }
            } catch (_: SecurityException) {
            } catch (_: IllegalArgumentException) {
            }
        }
        val now = SystemClock.elapsedRealtimeNanos()
        fun ageS(l: Location) = (now - l.elapsedRealtimeNanos) / 1e9
        fun acc(l: Location) = if (l.hasAccuracy()) l.accuracy.toDouble() else 500.0
        val recent = candidates.filter { ageS(it) * 1000 < maxAgeMs }
        if (recent.isEmpty()) return null
        // Vừa ra khỏi hầm: điểm mới (kém chính xác hơn) vẫn đúng hơn điểm chính xác từ lúc trước khi vào hầm
        val newest = recent.filter { acc(it) <= 150 }.minOfOrNull { ageS(it) }
        val fresh = if (newest == null) recent else recent.filter { ageS(it) <= newest + 15 }
        // Ưu tiên điểm chính xác; vị trí theo wifi/trạm (sai số hàng trăm mét) chỉ dùng khi không còn gì khác
        val good = fresh.filter { acc(it) <= 60 }.ifEmpty { fresh.filter { acc(it) <= 150 } }.ifEmpty { fresh }
        return good.minBy { acc(it) + ageS(it) * 3 }
    }

    /** Mô tả ngắn vị trí để ghi nhật ký: nguồn, sai số, độ cũ. */
    private fun describe(l: Location?): String {
        if (l == null) return "không có vị trí"
        val age = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000_000
        val acc = if (l.hasAccuracy()) "±${l.accuracy.toInt()}m" else "không rõ sai số"
        return "vị trí ${l.provider ?: "?"} $acc, ${age}s trước"
    }

    // ---------------------------------------------------------------- Theo dõi GPS khi đang dẫn đường

    @Volatile private var liveFix: Location? = null
    private var liveOn = false

    /** Bật GPS liên tục (1 giây/lần) trong lúc dẫn đường để có vị trí chính xác và hướng đi. */
    private fun startLiveLocation() {
        if (liveOn) return
        navStartAt = SystemClock.elapsedRealtime(); travelledM = 0.0; lastTrack = null
        // Dẫn đường lại trong 3 phút: dùng tiếp lộ trình cũ; chưa có lộ trình: nhắc chia sẻ
        val t = TripStore.get(prefs)
        if (t != null && prefs.tripEndedAt > 0) { prefs.tripEndedAt = 0L; prefs.log("Google Maps dẫn đường lại, dùng tiếp lộ trình ${t.destName ?: ""}") }
        if (t == null && !SelfNav.active) { TurnNotifier.remindShare(ctx); prefs.log("Chưa có lộ trình: đã nhắc chia sẻ chỉ đường") }
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        try {
            val used = LocationHub.add(ctx, onLive)
            liveOn = true
            prefs.log("Bật theo dõi GPS khi dẫn đường (${used.joinToString()})")
        } catch (e: Exception) {
            prefs.log("Không bật được GPS: ${e.message}")
        }
    }

    private val onLive: (Location) -> Unit = onLive@{ loc ->
        if (!liveOn) return@onLive
        track(loc)
        checkStill(loc)
        val cur = liveFix
        // Giữ điểm tốt hơn: mới hơn và không kém chính xác quá nhiều
        if (cur == null || !loc.hasAccuracy() || !cur.hasAccuracy() ||
            loc.accuracy <= cur.accuracy + 20 || loc.elapsedRealtimeNanos - cur.elapsedRealtimeNanos > 10_000_000_000L
        ) liveFix = loc
    }

    private fun stopLiveLocation() {
        if (!liveOn) return
        LocationHub.remove(ctx, onLive)
        liveOn = false
        liveFix = null
        still.reset(); lastGuide = null
    }

    /**
     * Dùng cho xem trước / gửi thử (Google Maps không chạy nên vị trí lưu sẵn có thể đã cũ):
     * xin một vị trí mới (tối đa 12 giây), không được thì dùng vị trí cũ trong vòng 1 ngày.
     * Chạy trên luồng nền.
     */
    @android.annotation.SuppressLint("MissingPermission")
    fun freshLocation(): Location? {
        bestLocation(60_000)?.let { return it }
        val fine = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val provider = when {
            Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
            fine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> null
        }
        var out: Location? = null
        if (provider != null) {
            val latch = java.util.concurrent.CountDownLatch(1)
            try {
                if (Build.VERSION.SDK_INT >= 30) {
                    lm.getCurrentLocation(provider, null, ctx.mainExecutor) { l -> out = l; latch.countDown() }
                } else {
                    @Suppress("DEPRECATION")
                    lm.requestSingleUpdate(provider, object : android.location.LocationListener {
                        override fun onLocationChanged(l: Location) { out = l; latch.countDown() }
                        @Deprecated("Deprecated in Java")
                        override fun onStatusChanged(p: String?, s: Int, b: android.os.Bundle?) {}
                        override fun onProviderEnabled(p: String) {}
                        override fun onProviderDisabled(p: String) {}
                    }, android.os.Looper.getMainLooper())
                }
                latch.await(12, java.util.concurrent.TimeUnit.SECONDS)
            } catch (e: Exception) {
                prefs.log("Không xin được vị trí mới: ${e.message}")
            }
        }
        return out ?: bestLocation(24 * 3600_000L)
    }
}
