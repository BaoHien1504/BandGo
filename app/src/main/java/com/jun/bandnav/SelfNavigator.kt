package com.jun.bandnav

/**
 * Bộ tự dẫn đường (không cần Google Maps): từ vị trí GPS và lộ trình có bước rẽ,
 * tạo chỉ dẫn giống thông báo Google Maps để đưa vào [TurnEngine].
 * Không dùng API Android nên kiểm tra được trên máy tính.
 */
class SelfNavigator(val trip: TripRoute, private val nowMs: () -> Long = { System.currentTimeMillis() }) {
    sealed class Out {
        /** Chỉ dẫn mới (hoặc khoảng cách đổi). turnAlong: vị trí ngã rẽ trên lộ trình. */
        class Step(val g: Guidance, val turnAlong: Double, val along: Double, val index: Int) : Out()
        /** Lệch khỏi lộ trình (đã lệch liên tục vài lần). */
        class OffRoute(val off: Double) : Out()
        /** Tới nơi. */
        object Arrived : Out()
        /** Không có gì mới (cùng chỉ dẫn, cùng khoảng cách làm tròn). */
        object Same : Out()
    }

    var along: Double? = null; private set
    private var offCount = 0
    private var lastKey: String? = null
    private var stepFloor = 0

    /** @param accuracy sai số GPS (m), null nếu không rõ. */
    fun update(here: LatLon, accuracy: Float?): Out {
        val limit = if ((accuracy ?: 50f) <= 30f) 50.0 else 80.0
        val pos = trip.locate(here, along)
        if (pos.off > limit) {
            offCount++
            return if (offCount >= 3) Out.OffRoute(pos.off) else Out.Same
        }
        offCount = 0
        // Không cho lùi quá nhiều (GPS nhảy): giữ quãng đã đi
        // GPS nhảy lùi một chút (hay gặp sát góc rẽ): giữ nguyên; chỉ nhận lùi khi lùi hẳn (quay đầu)
        val back = along?.let { pos.along < it - 80 } ?: false
        if (back) stepFloor = 0
        val a = along?.let { if (back) pos.along else maxOf(pos.along, it - 5) } ?: pos.along
        along = a
        val remain = trip.length - a
        if (remain <= 25) return Out.Arrived
        // Chỉ chuyển sang bước sau khi đã qua ngã rẽ ~12 m (sát góc, GPS hay chiếu lên đường sắp rẽ vào)
        val idx0 = trip.nextStep(a, passed = -12.0)
        // Đã qua bước nào thì không quay lại bước đó (GPS dao động sát góc rẽ)
        val idx = if (idx0 < 0) idx0 else maxOf(idx0, stepFloor)
        if (idx >= 0) stepFloor = idx
        if (idx < 0) return if (remain <= 60) Out.Arrived else Out.Same
        val st = trip.steps[idx]
        val d = (st.along - a).coerceAtLeast(0.0)
        if (st.maneuver == Maneuver.ARRIVE && d <= 25) return Out.Arrived
        val dRound = roundDist(d)
        val next = trip.steps.getOrNull(idx + 1)?.takeIf { it.along - st.along <= 250 && st.maneuver != Maneuver.ARRIVE }
        val g = Guidance(
            maneuver = st.maneuver,
            distanceM = dRound,
            distanceText = distText(dRound),
            street = when {
                st.maneuver == Maneuver.ARRIVE -> trip.destName ?: trip.streetOf(st)
                st.maneuver == Maneuver.ROUNDABOUT && st.exitNo != null -> "Lối ra ${st.exitNo}" + (st.street?.let { " · $it" } ?: "")
                else -> trip.streetOf(st)
            },
            instruction = trip.instructionOf(st),
            thenManeuver = next?.maneuver,
            thenText = next?.let { trip.instructionOf(it) },
            thenStreet = next?.let {
                when {
                    it.maneuver == Maneuver.ARRIVE -> trip.destName
                    it.maneuver == Maneuver.ROUNDABOUT -> trip.streetOf(it) ?: it.exitNo?.let { n -> "Lối ra $n" }
                    else -> trip.streetOf(it)
                }
            },
            eta = etaText(remain),
            stepId = idx,
            // Tên đường có thể được điền sau: khóa theo dữ liệu gốc để không bị coi là ngã rẽ mới (rung hai lần)
            keyName = st.street ?: "@${st.at.lat},${st.at.lon}",
        )
        val key = "$idx|$dRound|${g.eta}"
        if (key == lastKey) return Out.Same
        lastKey = key
        return Out.Step(g, st.along, a, idx)
    }

    /** Thời gian còn lại, giờ đến. Theo thời gian dự kiến của dịch vụ tìm đường (tỉ lệ theo quãng còn lại). */
    fun etaText(remain: Double): String {
        val sec = if (trip.durationS > 0 && trip.length > 0) trip.durationS * remain / trip.length
        else remain / (if (trip.vehicle == "car") 30 / 3.6 else 25 / 3.6)
        val min = Math.max(1, Math.round(sec / 60).toInt())
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs() + (sec * 1000).toLong() }
        val hhmm = "%02d:%02d".format(cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
        return "${durText(min)} · ${distText(roundDist(remain))} · Đến $hhmm"
    }

    companion object {
        /** Làm tròn như Google Maps: <100 m theo 10 m, <1 km theo 50 m, xa hơn theo 100 m. */
        fun roundDist(d: Double): Int = when {
            d < 100 -> (Math.round(d / 10) * 10).toInt()
            d < 1000 -> (Math.round(d / 50) * 50).toInt()
            else -> (Math.round(d / 100) * 100).toInt()
        }

        fun distText(m: Int): String =
            if (m < 1000) "${m}m" else "%.1fkm".format(java.util.Locale.ROOT, m / 1000.0).replace('.', ',').replace(",0km", "km")

        fun durText(min: Int): String =
            if (min < 60) "$min phút" else "${min / 60} giờ" + (if (min % 60 > 0) " ${min % 60} phút" else "")
    }
}
