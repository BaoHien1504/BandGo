package com.jun.bandnav

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper

/**
 * Một bộ theo dõi vị trí dùng chung khi dẫn đường. Trước đây phần dẫn đường và phần gửi band tự đăng ký riêng,
 * mỗi giây app bị gọi tới bốn lần cho cùng một vị trí. Gọi và nhận trên luồng chính.
 */
object LocationHub {
    private val clients = LinkedHashSet<(Location) -> Unit>()
    private var listener: LocationListener? = null
    private var using: List<String> = emptyList()

    private fun providers(lm: LocationManager): List<String> = buildList {
        if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
        if (Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER)) add(LocationManager.FUSED_PROVIDER)
        if (isEmpty() && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
    }

    /** Thêm một nơi nhận vị trí (1 giây/lần). @return các nguồn đang dùng, rỗng nếu không bật được. */
    @SuppressLint("MissingPermission")
    @Synchronized
    fun add(ctx: Context, client: (Location) -> Unit): List<String> {
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return emptyList()
        clients += client
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val want = providers(lm)
        if (listener != null && want == using) return using
        // Lần đầu, hoặc vừa bật / tắt thêm nguồn vị trí: đăng ký lại
        listener?.let { try { lm.removeUpdates(it) } catch (_: Exception) {} }
        listener = null; using = emptyList()
        if (want.isEmpty()) return using
        val l = object : LocationListener {
            override fun onLocationChanged(loc: Location) { if (!Sim.inner) for (c in snapshot()) c(loc) }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(p: String?, s: Int, b: android.os.Bundle?) {}
            override fun onProviderEnabled(p: String) {}
            override fun onProviderDisabled(p: String) {}
        }
        for (p in want) lm.requestLocationUpdates(p, 1000L, 0f, l, Looper.getMainLooper())
        listener = l; using = want
        return using
    }

    /** Mô phỏng trong app: đưa thẳng vị trí giả cho phần dẫn đường, không đụng tới vị trí của máy. */
    fun feed(loc: Location) { main.post { if (Sim.inner) for (c in snapshot()) c(loc) } }
    private val main = android.os.Handler(Looper.getMainLooper())

    @Synchronized private fun snapshot() = clients.toList()

    @Synchronized
    fun remove(ctx: Context, client: (Location) -> Unit) {
        clients -= client
        if (clients.isNotEmpty()) return
        listener?.let { try { (ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(it) } catch (_: Exception) {} }
        listener = null; using = emptyList()
    }
}
