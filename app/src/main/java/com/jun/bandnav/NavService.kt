package com.jun.bandnav

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import java.util.concurrent.Executors

/** Trạng thái tự dẫn đường (cho giao diện và [TurnEngine]). */
object SelfNav {
    /** Đang tự dẫn đường: bỏ qua chỉ dẫn từ Google Maps, không kiểm tra tên đường / hướng rẽ. */
    @Volatile var active = false; internal set
    /** Vị trí ngã rẽ hiện tại trên lộ trình (m). */
    @Volatile var turnAlong: Double? = null; internal set
    /** [turnAlong] tính trên lộ trình nào (TripRoute.createdAt): đổi lộ trình thì số cũ không dùng được nữa. */
    @Volatile var turnTrip = 0L; internal set
    /** Chỉ dẫn hiện tại (để hiện trong app). */
    @Volatile var guidance: Guidance? = null; internal set
    @Volatile var status: String = ""; internal set
    /** Sai số (m) của vị trí vừa bị bỏ vì kém chính xác quá, 0 = không có. */
    @Volatile var weak = 0; internal set
    /** Bắt đầu chờ vị trí từ lúc nào (elapsedRealtime). */
    @Volatile var waitSince = 0L; internal set
    /** Quãng đã đi trên lộ trình hiện tại (m). */
    @Volatile var along: Double = 0.0; internal set
    /** Chạy thử vừa bắt đầu lại từ đầu tuyến khi đang dẫn đường: đi lại từ bước đầu và vẽ lại ảnh. */
    @Volatile var restart = false
    /** Bật cùng Chạy thử: dừng Chạy thử thì dừng luôn. */
    @Volatile var withSim = false; internal set

    fun start(ctx: Context, withSim: Boolean = false) {
        this.withSim = withSim
        val i = Intent(ctx, NavService::class.java)
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
    }

    fun stop(ctx: Context) {
        ctx.startService(Intent(ctx, NavService::class.java).setAction(NavService.ACTION_STOP))
    }
}

/**
 * Tự dẫn đường bằng lộ trình của Vietmap / Goong / Valhalla / OSRM, không cần Google Maps.
 * Dịch vụ chạy nền (có thông báo thường trực), đọc GPS mỗi giây và đưa chỉ dẫn vào [TurnEngine].
 */
class NavService : Service() {
    companion object {
        const val ACTION_STOP = "com.jun.bandnav.STOP_NAV"
        private const val CHANNEL = "selfnav"
        private const val ID = 302
        private const val MAX_ACC = 120f

        /** Tải biển tốc độ và camera cho lộ trình đang đi (gọi lại khi vừa bật trong Cài đặt). */
        fun loadSigns(ctx: Context, prefs: Prefs, t: TripRoute) {
            if (!prefs.showSpeed && !prefs.showCam) { RoadSigns.clear(); return }
            Thread { RoadSigns.load(ctx.cacheDir, t) { prefs.log(it) } }.start()
        }
    }

    private lateinit var prefs: Prefs
    private var engine: TurnEngine? = null
    private var nav: SelfNavigator? = null
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var rerouting = false
    private var lastReroute = 0L
    private var finished = false
    private var lastFixAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            prefs.log("Tự dẫn đường: đã dừng")
            finish(arrived = false)
            return START_NOT_STICKY
        }
        startFg("Đang bắt đầu dẫn đường…", null)
        val t = TripStore.get(prefs)
        if (SelfNav.active) {
            // Đang dẫn đường mà chọn điểm đến mới: đổi sang lộ trình mới
            if (t != null && t.steps.isNotEmpty() && t.createdAt != nav?.trip?.createdAt) {
                nav = SelfNavigator(t)
                fillNames(t)
                prefs.log(LogBook.TRIP_MARK + (t.destName ?: "điểm đến"))
                prefs.log("Tự dẫn đường: đổi sang ${TripStore.describe(t)}")
            }
            return START_NOT_STICKY
        }
        if (t == null || t.steps.isEmpty()) {
            prefs.log("Tự dẫn đường: chưa có lộ trình có bước rẽ")
            stopSelf(); return START_NOT_STICKY
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            prefs.log("Tự dẫn đường: chưa cấp quyền vị trí")
            stopSelf(); return START_NOT_STICKY
        }
        SelfNav.active = true
        SelfNav.restart = false
        SelfNav.guidance = null; SelfNav.turnAlong = null; SelfNav.along = 0.0
        SelfNav.status = "Đang chờ GPS…"
        SelfNav.weak = 0
        SelfNav.waitSince = SystemClock.elapsedRealtime()
        finished = false
        nav = SelfNavigator(t)
        engine = TurnEngine(applicationContext)
        prefs.tripEndedAt = 0L
        GoongUsage.tripStarted()
        TurnNotifier.cancelRemind(this)
        prefs.log(LogBook.TRIP_MARK + (t.destName ?: "điểm đến"))
        prefs.log("Tự dẫn đường: ${TripStore.describe(t)}, ${t.steps.size} bước")
        fillNames(t)
        startGps()
        return START_NOT_STICKY
    }

    private val onLocation: (Location) -> Unit = { onFix(it) }

    private fun startGps() {
        try {
            if (LocationHub.add(applicationContext, onLocation).isEmpty()) {
                SelfNav.status = "Vị trí (GPS) đang tắt"
                prefs.log("Tự dẫn đường: GPS đang tắt")
            }
        } catch (e: Exception) {
            prefs.log("Tự dẫn đường: không bật được GPS (${e.message})")
        }
    }

    private fun onFix(loc: Location) {
        if (finished) return
        // Hai nguồn (GPS + fused) cùng báo: bỏ bớt điểm sát nhau
        val now = SystemClock.elapsedRealtime()
        // Điểm sai số lớn: bỏ, và không để nó chặn mất điểm tốt đến ngay sau
        if (loc.hasAccuracy() && loc.accuracy > MAX_ACC) { SelfNav.weak = loc.accuracy.toInt(); return }
        if (now - lastFixAt < 700) return
        lastFixAt = now
        SelfNav.weak = 0
        if (nav == null || rerouting) return
        if (SelfNav.restart) {
            SelfNav.restart = false
            nav = SelfNavigator(nav!!.trip)
            engine?.restartSteps()
        }
        val n = nav ?: return
        when (val o = n.update(LatLon(loc.latitude, loc.longitude), if (loc.hasAccuracy()) loc.accuracy else null)) {
            is SelfNavigator.Out.Step -> {
                SelfNav.turnAlong = o.turnAlong
                SelfNav.turnTrip = n.trip.createdAt
                SelfNav.along = o.along
                SelfNav.guidance = o.g
                SelfNav.status = "${o.g.distanceText} · ${o.g.instruction}"
                updateFg(o.g)
                engine?.onGuidance(o.g)
            }
            is SelfNavigator.Out.OffRoute -> reroute(loc, o.off)
            SelfNavigator.Out.Arrived -> {
                // Không gửi thêm ảnh "0 m": màn hình đến nơi gửi ngay sau đó (gửi dồn hai lần dễ làm band ngắt kết nối)
                engine?.markArrived(n.trip.destName)
                prefs.log("Tự dẫn đường: đã đến nơi")
                finish(arrived = true)
            }
            SelfNavigator.Out.Same -> n.along?.let { SelfNav.along = it }
        }
        if (!finished && !rerouting) engine?.checkCamera()
    }

    private fun fillNames(t: TripRoute) {
        loadSigns(applicationContext, prefs, t)
        if (RoadNames.missing(t).isEmpty()) return
        MapTiles.cacheDir = applicationContext.cacheDir
        Thread { RoadNames.fill(t) { prefs.log(it) } }.start()
    }

    private fun reroute(loc: Location, off: Double) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastReroute < 20_000) return
        lastReroute = now
        val t = nav?.trip ?: return
        rerouting = true
        SelfNav.status = "Lệch lộ trình, đang tìm đường mới…"
        prefs.log("Tự dẫn đường: lệch lộ trình ${off.toInt()}m, tính lại…")
        val here = LatLon(loc.latitude, loc.longitude)
        val passed = nav?.along ?: 0.0
        worker.execute {
            try {
                val via = t.via.filter { t.locate(it).along > passed + 30 }
                val r = Router.route(here, t.dest, via, t.vehicle, prefs.routeKeys) { prefs.log(it) }
                val nt = TripRoute.of(r, t.dest, t.destName, via, t.vehicle)
                TripStore.set(prefs, nt)
                if (!finished) {
                    nav = SelfNavigator(nt)
                    fillNames(nt)
                    SelfNav.status = "Đã tìm đường mới"
                    prefs.log("Đã tính lại lộ trình: ${TripStore.describe(nt)}")
                }
                TripStore.prefetchMap(prefs, nt)
            } catch (e: Exception) {
                SelfNav.status = "Không tìm được đường mới (${e.message})"
                prefs.log("Không tính lại được lộ trình: ${e.message}")
            } finally {
                rerouting = false
            }
        }
    }

    private fun finish(arrived: Boolean) {
        if (finished && !SelfNav.active) { stopSelf(); return }
        finished = true
        LocationHub.remove(applicationContext, onLocation)
        val e = engine
        engine = null
        SelfNav.active = false
        RoadSigns.clear()
        SelfNav.turnAlong = null
        SelfNav.guidance = null
        SelfNav.status = if (arrived) "Đã đến nơi" else "Đã dừng dẫn đường"
        // Trả mặt đồng hồ cũ (đến nơi: hiện màn hình đến nơi trước)
        e?.onNavigationEnded()
        if (arrived) TripStore.clear(prefs)
        // Tới nơi hoặc dừng dẫn đường thì mô phỏng dừng theo
        if (Sim.state != Sim.State.IDLE && (arrived || SelfNav.withSim)) {
            if (arrived) prefs.log("Chạy thử: đã đến nơi, tự dừng")
            Sim.stop(this)
        }
        SelfNav.withSim = false
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        if (!finished) finish(arrived = false)
        worker.shutdown()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- Thông báo thường trực

    private fun notification(text: String, g: Guidance?): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Đang dẫn đường".tr(), NotificationManager.IMPORTANCE_LOW).apply {
                description = "Thông báo thường trực khi BandGo tự dẫn đường".tr()
            })
        }
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 3, Intent(this, NavService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setSmallIcon(android.R.drawable.ic_menu_directions)
            .setContentTitle((g?.let { "${it.distanceText ?: ""} · ${it.instruction}" } ?: "BandGo đang dẫn đường").tr())
            .setContentText((g?.eta ?: text).tr())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_NAVIGATION)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Dừng".tr(), stop).build())
            .build()
    }

    private fun startFg(text: String, g: Guidance?) {
        val n = notification(text, g)
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        else startForeground(ID, n)
    }

    private fun updateFg(g: Guidance) {
        getSystemService(NotificationManager::class.java)?.notify(ID, notification("", g))
    }
}
