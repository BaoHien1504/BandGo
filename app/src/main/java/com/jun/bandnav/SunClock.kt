package com.jun.bandnav

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Giờ mặt trời mọc / lặn theo vị trí (công thức NOAA, sai số khoảng 1–2 phút). */
object SunClock {
    /** Vị trí dùng khi chưa biết đang ở đâu: TP.HCM. */
    val DEFAULT = LatLon(10.78, 106.70)

    /** @return (mọc, lặn) tính bằng ms, null nếu ngày đó mặt trời không mọc / không lặn. */
    fun riseSet(at: LatLon, day: LocalDate, zone: ZoneId): Pair<Long, Long>? {
        // Giữa trưa theo giờ địa phương của ngày cần tính
        val noon = day.atTime(12, 0).atZone(zone).toInstant()
        val jc = (noon.toEpochMilli() / 86_400_000.0 + 2440587.5 - 2451545.0) / 36525.0
        val l0 = Math.toRadians((280.46646 + jc * (36000.76983 + jc * 0.0003032)) % 360)
        val m = Math.toRadians(357.52911 + jc * (35999.05029 - 0.0001537 * jc))
        val e = 0.016708634 - jc * (0.000042037 + 0.0000001267 * jc)
        val center = sin(m) * (1.914602 - jc * (0.004817 + 0.000014 * jc)) + sin(2 * m) * (0.019993 - 0.000101 * jc) + sin(3 * m) * 0.000289
        val omega = Math.toRadians(125.04 - 1934.136 * jc)
        val lambda = Math.toRadians(Math.toDegrees(l0) + center - 0.00569 - 0.00478 * sin(omega))
        val eps = Math.toRadians(23.0 + (26.0 + (21.448 - jc * 46.815) / 60) / 60 + 0.00256 * cos(omega))
        val decl = asin(sin(eps) * sin(lambda))
        val y = tan(eps / 2).let { it * it }
        val eqMin = 4 * Math.toDegrees(y * sin(2 * l0) - 2 * e * sin(m) + 4 * e * y * sin(m) * cos(2 * l0) - 0.5 * y * y * sin(4 * l0) - 1.25 * e * e * sin(2 * m))
        val la = Math.toRadians(at.lat)
        val cosH = cos(Math.toRadians(90.833)) / (cos(la) * cos(decl)) - tan(la) * tan(decl)
        if (cosH !in -1.0..1.0) return null
        val half = Math.toDegrees(acos(cosH)) * 4          // phút từ trưa mặt trời tới lúc lặn
        val solarNoon = 720 - 4 * at.lon - eqMin           // phút UTC
        // Trưa mặt trời gần với trưa địa phương nhất
        val base = noon.toEpochMilli() / 86_400_000L * 86_400_000L
        var sn = base + (solarNoon * 60_000).toLong()
        while (sn - noon.toEpochMilli() > 43_200_000L) sn -= 86_400_000L
        while (noon.toEpochMilli() - sn > 43_200_000L) sn += 86_400_000L
        val h = (half * 60_000).toLong()
        return (sn - h) to (sn + h)
    }

    fun isNight(at: LatLon?, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val day = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val (rise, set) = riseSet(at ?: DEFAULT, day, zone) ?: return false
        return now < rise || now >= set
    }

    /** Giờ mặt trời lặn hôm nay, dạng "17:36". */
    fun sunsetText(at: LatLon?, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String? {
        val day = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val set = riseSet(at ?: DEFAULT, day, zone)?.second ?: return null
        val t = Instant.ofEpochMilli(set).atZone(zone)
        return "%02d:%02d".format(java.util.Locale.ROOT, t.hour, t.minute)
    }
}
