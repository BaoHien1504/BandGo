package com.jun.bandnav

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double)

object Geo {
    private const val R = 6371000.0

    fun toRad(d: Double) = d * PI / 180.0
    fun toDeg(r: Double) = r * 180.0 / PI

    fun distance(a: LatLon, b: LatLon): Double {
        val dLat = toRad(b.lat - a.lat)
        val dLon = toRad(b.lon - a.lon)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(toRad(a.lat)) * cos(toRad(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * R * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Hướng từ a tới b, 0..360 độ, 0 = Bắc, chiều kim đồng hồ. */
    fun bearing(a: LatLon, b: LatLon): Double {
        val p1 = toRad(a.lat)
        val p2 = toRad(b.lat)
        val dl = toRad(b.lon - a.lon)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return norm360(toDeg(atan2(y, x)))
    }

    /** Điểm cách `from` một đoạn `meters` theo hướng `bearingDeg`. */
    fun destination(from: LatLon, bearingDeg: Double, meters: Double): LatLon {
        val d = meters / R
        val b = toRad(bearingDeg)
        val p1 = toRad(from.lat)
        val l1 = toRad(from.lon)
        val p2 = asin(sin(p1) * cos(d) + cos(p1) * sin(d) * cos(b))
        val l2 = l1 + atan2(sin(b) * sin(d) * cos(p1), cos(d) - sin(p1) * sin(p2))
        return LatLon(toDeg(p2), toDeg(l2))
    }

    fun norm360(d: Double): Double {
        var x = d % 360.0
        if (x < 0) x += 360.0
        return x
    }

    /** Đưa góc về khoảng -180..180 (dương = lệch sang phải). */
    fun normalize(a: Double): Double {
        var x = norm360(a)
        if (x > 180) x -= 360
        return x
    }

    /** Hiệu góc nhỏ nhất giữa hai hướng, 0..180. */
    fun angleDiff(a: Double, b: Double): Double {
        val d = kotlin.math.abs(norm360(a) - norm360(b))
        return if (d > 180) 360 - d else d
    }

    /** Chiếu (Đông, Bắc) theo mét quanh gốc `origin` (đủ chính xác cho vài trăm mét). */
    fun toLocal(origin: LatLon, p: LatLon): Pair<Double, Double> {
        val east = toRad(p.lon - origin.lon) * R * cos(toRad(origin.lat))
        val north = toRad(p.lat - origin.lat) * R
        return east to north
    }
}
