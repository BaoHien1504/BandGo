package com.jun.bandnav

/** Mốc cập nhật thêm khi band dùng HUD: không có bản đồ nên số mét phải sát thực tế hơn. */
object HudSteps {
    private val MARKS = intArrayOf(50, 100, 200, 300, 400, 500)
    /** Mới gửi cách đây chưa tới chừng này mét thì thôi. */
    private const val MIN_MOVE_M = 30
    /** Còn ít hơn chừng này giây là tới ngã rẽ: hình không kịp lên. */
    private const val MIN_LEFT_S = 4.0
    /** Sắp tới lúc báo rẽ trong chừng này giây: nhường, để lần báo rẽ không phải chờ. */
    private const val BEFORE_ALERT_S = 6.0

    /** Mốc nhỏ nhất đã qua; null nếu còn xa hơn 500 m. */
    private fun mark(d: Int): Int? = MARKS.firstOrNull { d <= it }

    /**
     * Có nên cập nhật lúc này không.
     * @param d còn bao nhiêu mét tới ngã rẽ, [shown] là số mét đang hiện trên band
     * @param alert mốc báo rẽ, [alerted] đã báo chưa
     * @param last100 cho cập nhật từ 100 m trở xuống
     */
    fun due(d: Int, shown: Int?, speed: Double?, alert: Int, alerted: Boolean, last100: Boolean): Boolean {
        val m = mark(d) ?: return false
        if (m <= 100 && !last100) return false
        if (shown != null && ((mark(shown) ?: Int.MAX_VALUE) <= m || shown - d < MIN_MOVE_M)) return false
        val v = speed ?: 0.0
        if (d < v * MIN_LEFT_S) return false
        return alerted || d - alert >= maxOf(40.0, v * BEFORE_ALERT_S)
    }
}
