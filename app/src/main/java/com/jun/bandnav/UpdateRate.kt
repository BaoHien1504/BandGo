package com.jun.bandnav

/** Tần suất đổi hình trên band (không kể lúc có bước mới và lúc báo rẽ, hai lúc này luôn gửi). */
object UpdateRate {
    const val SAVE = 0
    const val NORMAL = 1
    const val DENSE = 2
    const val CUSTOM = 3
    /** Giá trị "gần tới" của bản cũ: chỉ một mốc 100 m. */
    const val ONLY_100 = -1

    val FAR_OPTIONS = listOf(0, 200, 300, 500, 1000, 2000, 5000)
    val NEAR_OPTIONS = listOf(0, 50, 100, 150, 200)

    /** Từ đây trở vào thì theo mốc "gần tới". */
    private const val NEAR_FROM_M = 500
    /** Sắp tới lúc báo rẽ trong chừng này giây: nhường, để lần báo rẽ không phải chờ. */
    private const val BEFORE_ALERT_S = 6.0
    /** Còn ít hơn chừng này giây là tới ngã rẽ: hình không kịp lên. */
    private const val MIN_LEFT_S = 4.0

    /**
     * @param far còn xa: qua mỗi mốc này (m) thì đổi hình, 0 = tắt
     * @param marks các mốc (m, tăng dần) từ 500 m trở vào
     * @param last100 luôn đổi hình ở 100 m (khi đã báo rẽ từ xa hơn hẳn)
     * @param classicHud HUD dùng mốc riêng của nó (xem [HudSteps])
     * @param gapS hai lần đổi hình cách nhau ít nhất chừng này giây
     */
    class Plan(val far: Int, val marks: List<Int>, val last100: Boolean, val classicHud: Boolean, private val gapS: Double, private val exact: Boolean) {
        /** Qua mốc xa nhưng mới gửi cách đây chưa tới ngần này mét thì thôi. */
        val farGap: Int get() = minOf(TurnEngine.KM_MIN_GAP_M, far * 6 / 10)

        /** Còn xa thì theo [far]; đã vào khoảng có mốc gần thì thôi, để hai loại mốc không chen nhau. */
        fun farOk(d: Int): Boolean = marks.isEmpty() || d >= NEAR_FROM_M - 20

        /** Có nên đổi hình lúc này không. [d] còn bao nhiêu mét, [shown] số mét đang hiện trên band. */
        fun due(d: Int, shown: Int?, speed: Double?, alert: Int, alerted: Boolean): Boolean {
            val m = marks.firstOrNull { d <= it } ?: return false
            val v = speed ?: 0.0
            if (shown != null) {
                if (shown <= m) return false // mốc này đã gửi, hoặc lần gửi trước đã sát hơn
                if (shown - d < maxOf(30.0, v * gapS)) return false
            }
            // Mốc bị bỏ vì sát lần gửi trước thì bỏ hẳn, không gửi bù ở giữa hai mốc
            if (exact && d < m - maxOf(25.0, v * 2.5)) return false
            if (d < v * MIN_LEFT_S) return false
            return alerted || d - alert >= maxOf(40.0, v * BEFORE_ALERT_S)
        }
    }

    fun plan(mode: Int, far: Int, near: Int): Plan = when (mode) {
        SAVE -> Plan(0, emptyList(), last100 = false, classicHud = false, gapS = 0.0, exact = false)
        DENSE -> Plan(300, listOf(100, 200, 400), last100 = true, classicHud = false, gapS = 7.0, exact = true)
        CUSTOM -> if (near == ONLY_100) Plan(far, emptyList(), last100 = true, classicHud = true, gapS = 0.0, exact = false)
            else Plan(far, if (near <= 0) emptyList() else (near..NEAR_FROM_M step near).toList(), last100 = false, classicHud = false, gapS = 3.0, exact = false)
        else -> Plan(500, emptyList(), last100 = true, classicHud = true, gapS = 0.0, exact = false)
    }

    /** Mức tương ứng với hai mục cài đặt của bản cũ. */
    fun fromOld(far: Int, near100: Boolean): Int = when {
        far == 500 && near100 -> NORMAL
        far == 0 && !near100 -> SAVE
        else -> CUSTOM
    }

    /** Đi 40 km/h thì mấy giây một lần. */
    fun seconds(step: Int): Double = step / (40 / 3.6)
}
