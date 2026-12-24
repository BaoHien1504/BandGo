package com.jun.bandnav

/** Bảng màu màn hình band. [DAY] cho ban ngày (dễ đọc ngoài nắng), [NIGHT] cho trời tối. */
class BandColors private constructor(
    val night: Boolean,
    val mapBg: Int, val road: Int, val roadMajor: Int, val route: Int, val routeEdge: Int, val me: Int,
    val label: Int, val halo: Int,
    val bar: Int, val barLine: Int, val clock: Int, val eta: Int, val dim: Int,
    val card: Int, val big: Int,
) {
    companion object {
        private fun c(v: Long) = v.toInt()
        val DAY = BandColors(
            false, c(0xFFF3EFE6), c(0xFFB9C1D1), c(0xFFAAB3C6), c(0xFF3B2BE6), c(0xFF16107A), c(0xFF1A73E8),
            c(0xFF3C4043), c(0xFFFFFFFF),
            c(0xFFFFFFFF), c(0xFFDADCE0), c(0xFF202124), c(0xFF188038), c(0xFF5F6368),
            c(0xFFFFFFFF), c(0xFF0D5C55),
        )
        val NIGHT = BandColors(
            true, c(0xFF111922), c(0xFF2F3B48), c(0xFF435262), c(0xFF7F9BFF), c(0xFF24368F), c(0xFF1A73E8),
            c(0xFFD5DDE5), c(0xFF111922),
            c(0xFF0B1016), c(0xFF26313C), c(0xFFF1F3F4), c(0xFF5CD98B), c(0xFFA3AFBA),
            c(0xFF1B2630), c(0xFF5FD3C4),
        )

        /** Theo cài đặt "Màn hình band"; tự động thì xét mặt trời đã lặn ở [at] chưa. */
        fun of(prefs: Prefs, at: LatLon?): BandColors = when (prefs.bandTheme) {
            1 -> DAY
            2 -> NIGHT
            else -> if (SunClock.isNight(at)) NIGHT else DAY
        }
    }
}
