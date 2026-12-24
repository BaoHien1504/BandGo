package com.jun.bandnav

/** Nhận ra lúc xe đứng yên một chỗ (đèn đỏ, kẹt xe). Mỗi lần dừng chỉ báo một lần. */
class StillWatch {
    companion object {
        /** Đứng yên chừng này thì báo. */
        const val WAIT_MS = 20_000L
        /** GPS lúc đứng yên vẫn nhích qua lại chừng này mét. */
        const val MOVE_M = 15.0
        /** Đã báo rồi thì phải đi xa hơn mức này mới tính là lần dừng khác. */
        const val LEAVE_M = 30.0
    }

    private var at: LatLon? = null
    private var since = 0L
    private var done = false

    fun reset() { at = null; done = false }

    /** Có vị trí mới. @return true khi đã đứng yên đủ lâu mà chưa báo; làm xong việc thì gọi [handled]. */
    fun update(p: LatLon, accuracyM: Float, now: Long): Boolean {
        if (accuracyM > 40f) return false
        val a = at
        if (a == null || Geo.distance(a, p) > (if (done) LEAVE_M else MOVE_M)) { at = p; since = now; done = false; return false }
        return !done && now - since >= WAIT_MS
    }

    fun handled() { done = true }
}
