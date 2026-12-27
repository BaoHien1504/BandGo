package com.jun.bandnav

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import com.jun.bandnav.band.FacePacker
import java.io.ByteArrayOutputStream

/**
 * Dựng mặt đồng hồ dẫn đường cho Band 9 Pro (336×480), kiểu Google Maps:
 *   banner xanh ngọc (mũi tên + khoảng cách + tên đường, giờ ở góc phải do script Lua vẽ),
 *   ô "Sau đó" dưới banner, bản đồ nền kem với lộ trình xanh tím, thanh thời gian còn lại ở dưới.
 */
object NavFace {
    const val W = 336
    const val H = 480
    const val PREVIEW_W = 230
    const val PREVIEW_H = 328

    private const val TEAL = 0xFF0D5C55.toInt()
    private const val TEAL_DARK = 0xFF074640.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    val BANNER = RectF(10f, 8f, W - 10f, 128f)
    private val THEN_TAB = RectF(10f, 98f, 162f, 168f)
    private val ETA_BAR = RectF(0f, 430f, W.toFloat(), H.toFloat())

    /** Mã mặt dẫn đường đều bắt đầu bằng tiền tố này, để nhận ra và dọn dẹp. */
    const val ID_PREFIX = "7711"

    /** Mỗi lần gửi một mã mới (12 chữ số như mã mặt thật), tránh band dùng lại ảnh cũ. */
    fun newId(): String {
        val t = (System.currentTimeMillis() / 100) % 100_000_000L
        return ID_PREFIX + String.format(java.util.Locale.ROOT, "%08d", t)
    }

    fun label(m: String): String = when (m) {
        Maneuver.LEFT -> "RẼ TRÁI"
        Maneuver.RIGHT -> "RẼ PHẢI"
        Maneuver.SLIGHT_LEFT -> "CHẾCH TRÁI"
        Maneuver.SLIGHT_RIGHT -> "CHẾCH PHẢI"
        Maneuver.SHARP_LEFT -> "QUẸO GẮT TRÁI"
        Maneuver.SHARP_RIGHT -> "QUẸO GẮT PHẢI"
        Maneuver.UTURN -> "QUAY ĐẦU"
        Maneuver.ROUNDABOUT -> "VÒNG XOAY"
        Maneuver.STRAIGHT -> "ĐI THẲNG"
        Maneuver.ARRIVE -> "ĐẾN NƠI"
        Maneuver.KEEP_LEFT -> "GIỮ BÊN TRÁI"
        Maneuver.KEEP_RIGHT -> "GIỮ BÊN PHẢI"
        Maneuver.MERGE -> "NHẬP LÀN"
        Maneuver.RAMP_LEFT -> "LỐI RA TRÁI"
        Maneuver.RAMP_RIGHT -> "LỐI RA PHẢI"
        Maneuver.FERRY -> "LÊN PHÀ"
        else -> "TIẾP TỤC"
    }

    internal fun exitNo(g: Guidance): Int? =
        Regex("""Lối ra (\d+)""").find(g.street.orEmpty())?.groupValues?.get(1)?.toIntOrNull()

    /**
     * Màn hình band. Không có bản đồ (scene null hoặc không có đường) thì dùng bộ HUD ([HudFace]).
     * @param clock vẽ giờ lên ảnh (chỉ dùng cho ảnh xem trước; trên band giờ do script Lua vẽ)
     */
    fun drawScreen(scene: TurnScene?, g: Guidance, meDistM: Double?, clock: String? = null, col: BandColors = BandColors.DAY, signs: BandSigns? = null, near: Boolean = false, exitDeg: Double? = null, hudStyle: Int = 0, shape: JunctionShape? = null): Bitmap {
        if (scene == null || scene.roads.isEmpty()) return HudFace.draw(hudStyle, g, near, exitDeg, clock, col, signs, shape)
        val blocked = ArrayList<RectF>()
        blocked.add(BANNER)
        if (g.thenManeuver != null) blocked.add(THEN_TAB)
        blocked.add(ETA_BAR)
        if (signs != null) blocked.add(RectF(SIGN_X - 41f, 138f, W.toFloat(), (if (signs.cam && signs.limit != null) 282f else 210f) + (if (signs.camM != null) SignArt.TAG_H else 0f)))
        val bmp = TurnRenderer.draw(scene, meDistM, blocked, col)
        val c = Canvas(bmp)
        drawBottomBar(c, g.eta, clock, col)
        drawThen(c, g)
        drawBanner(c, g, null)
        drawSigns(c, signs)
        return bmp
    }

    /** Tâm cột biển báo bên phải bản đồ. */
    private const val SIGN_X = 288f

    /** Biển tốc độ, bên dưới là hình camera khi đang ở đường có camera. Không có biển thì camera lên thay chỗ. */
    private fun drawSigns(c: Canvas, s: BandSigns?) {
        s ?: return
        s.limit?.let { SignArt.speed(c, SIGN_X, 174f, 32f, it) }
        if (s.cam) SignArt.camera(c, SIGN_X - 32f, if (s.limit != null) 214f else 142f, 64f, s.camM)
    }

    /** Giữa mép trái banner và chữ (bắt đầu ở x = 112). */
    private val ICON_CX get() = (BANNER.left + 112f) / 2f

    internal fun bannerStreet(g: Guidance): String {
        // "Rẽ phải để tới X": mũi tên đã nói hướng, dòng này chỉ cần "tới X"
        val st = g.street ?: return g.instruction.substringAfter(" để ", g.instruction)
        return if (fold(g.instruction).contains("huong ve") || fold(g.instruction).contains("ve phia")) "về hướng $st" else st
    }

    private fun drawBanner(c: Canvas, g: Guidance, clock: String?) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TEAL }
        c.drawRoundRect(BANNER, 22f, 22f, bg)
        ManeuverIcon.draw(c, g.maneuver, ICON_CX, BANNER.centerY(), 82f, WHITE, exitNo(g), bg = TEAL)
        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val left = 112f
        val maxW = BANNER.right - 14f - left
        val dist = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold; textSize = 38f; color = WHITE }
        val dText = g.distanceText?.replaceFirstChar { it.uppercase() }?.tr() ?: NavFace.label(g.maneuver).lowercase().replaceFirstChar { it.uppercase() }.tr()
        // giờ nằm phía trên dòng này (y 8–30) nên không cần chừa chỗ theo chiều ngang
        while (dist.textSize > 26f && dist.measureText(dText) > maxW) dist.textSize -= 1f
        c.drawText(TextUtils.ellipsize(dText, dist, maxW, TextUtils.TruncateAt.END).toString(), left, 66f, dist)
        val st = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 25f; color = WHITE }
        val text = bannerStreet(g).tr()
        while (st.textSize > 18f && st.measureText(text) > maxW) st.textSize -= 1f
        c.drawText(TextUtils.ellipsize(text, st, maxW, TextUtils.TruncateAt.END).toString(), left, 104f, st)
        if (clock != null) {
            val ck = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 17f; color = 0xFFCFE7E4.toInt(); textAlign = Paint.Align.CENTER }
            c.drawText(clock, 251f, 27f, ck)
        }
    }

    /** Ô "Sau đó" dính dưới banner. */
    private fun drawThen(c: Canvas, g: Guidance) {
        val m = g.thenManeuver ?: return
        val r = 22f
        val p = android.graphics.Path().apply {
            addRoundRect(THEN_TAB, floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r), android.graphics.Path.Direction.CW)
        }
        c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TEAL_DARK })
        val t = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE; textSize = 22f }
        val then = "Sau đó".tr()
        val adv = t.measureText(then)
        c.drawText(then, 24f, 154f, t)
        ManeuverIcon.draw(c, m, 24f + adv + 26f, 146.5f, 36f, WHITE, bg = TEAL_DARK)
    }

    /** Vùng giờ hiện tại ở thanh dưới (giờ do script Lua vẽ trên band; ảnh xem trước thì vẽ ở đây). */
    const val CLOCK_X = 30f
    const val CLOCK_SIZE = 32f

    /**
     * Thanh dưới: bên trái là giờ hiện tại cỡ lớn (Lua vẽ), bên phải là giờ đến nơi từ Google Maps.
     * @param clock chỉ truyền khi vẽ ảnh xem trước.
     */
    internal fun drawBottomBar(c: Canvas, eta: String?, clock: String?, col: BandColors, rightText: String? = null) {
        c.drawRect(ETA_BAR, Paint().apply { color = col.bar })
        c.drawRect(ETA_BAR.left, ETA_BAR.top, ETA_BAR.right, ETA_BAR.top + 1f, Paint().apply { color = col.barLine })
        val baseline = ETA_BAR.top + 36f
        if (clock != null) {
            c.drawText(clock, CLOCK_X, baseline, TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.DEFAULT_BOLD; textSize = CLOCK_SIZE; color = col.clock
            })
        }
        val right = W - 30f
        val minX = CLOCK_X + 100f
        if (rightText != null) {
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 18f; color = col.dim; textAlign = Paint.Align.RIGHT }
            c.drawText(rightText.tr(), right, baseline - 3f, p)
            return
        }
        val text = eta?.takeIf { it.isNotBlank() } ?: return
        // "Đến nơi lúc 13:51 · 12 phút" → nhãn "Đến" nhỏ + giờ đậm (xanh), phần còn lại nhỏ phía trước nếu vừa
        val parts = text.split("·", "•").map { it.trim() }.filter { it.isNotEmpty() }
        val timeRe = Regex("""\d{1,2}[:h]\d{2}""")
        val arrive = parts.firstOrNull { timeRe.containsMatchIn(it) && fold(it).let { f -> f.contains("den") || f.contains("arriv") } }
            ?: parts.firstOrNull { timeRe.containsMatchIn(it) }
        val bold = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 26f; color = col.eta; textAlign = Paint.Align.RIGHT }
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 18f; color = col.dim; textAlign = Paint.Align.RIGHT }
        if (arrive != null) {
            val time = timeRe.find(arrive)!!.value
            c.drawText(time, right, baseline, bold)
            val label = "Đến ".tr()
            c.drawText(label, right - bold.measureText(time), baseline - 2f, small)
        } else {
            // Không có giờ đến: hiện nguyên chữ (vd "12 phút"), thu nhỏ cho vừa
            var t = (parts.firstOrNull() ?: text).tr()
            while (bold.measureText(t) > right - minX && bold.textSize > 16f) bold.textSize -= 1f
            if (bold.measureText(t) > right - minX) t = TextUtils.ellipsize(t, bold, right - minX, TextUtils.TruncateAt.END).toString()
            c.drawText(t, right, baseline, bold)
        }
    }

    /**
     * Màn hình "Đã đến nơi": tên điểm đến, quãng đường và thời gian chuyến đi.
     * @param distText ví dụ "3,7 km"; durText ví dụ "9 phút"; null thì bỏ dòng đó.
     */
    fun drawArrival(destName: String?, distText: String?, durText: String?, clock: String? = null, col: BandColors = BandColors.DAY, hud: Boolean = false): Bitmap {
        if (hud) return HudFace.drawArrival(destName, distText, durText, clock, col)
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(col.mapBg)
        // Banner giống lúc dẫn đường (giờ do script Lua vẽ ở góc trên)
        c.drawRoundRect(BANNER, 22f, 22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TEAL })
        ManeuverIcon.draw(c, Maneuver.ARRIVE, ICON_CX, BANNER.centerY(), 82f, WHITE, bg = TEAL)
        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val left = 112f
        val maxW = BANNER.right - 14f - left
        val done = "Đã đến nơi".tr()
        val dp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold; textSize = 34f; color = WHITE }
        while (dp.textSize > 24f && dp.measureText(done) > maxW) dp.textSize -= 1f
        c.drawText(done, left, 66f, dp)
        val name = destName?.takeIf { it.isNotBlank() } ?: "Điểm đến".tr()
        val st = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 24f; color = WHITE }
        while (st.textSize > 18f && st.measureText(name) > maxW) st.textSize -= 1f
        c.drawText(TextUtils.ellipsize(name, st, maxW, TextUtils.TruncateAt.END).toString(), left, 104f, st)

        // Hai ô số liệu
        val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col.card }
        val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold; textSize = 54f; color = col.big; textAlign = Paint.Align.CENTER }
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 21f; color = col.dim; textAlign = Paint.Align.CENTER }
        var y = 150f
        for ((value, label) in listOf(distText?.tr() to "quãng đường".tr(), durText?.tr() to "thời gian".tr())) {
            if (value == null) continue
            val r = RectF(20f, y, W - 20f, y + 130f)
            c.drawRoundRect(r, 22f, 22f, card)
            while (big.textSize > 30f && big.measureText(value) > r.width() - 30f) big.textSize -= 2f
            c.drawText(value, W / 2f, y + 72f, big)
            c.drawText(label, W / 2f, y + 108f, small)
            y += 148f
        }
        drawBottomBar(c, null, clock, col, rightText = "Sắp trả mặt cũ")
        return bmp
    }

    /** Ghép thành file mặt đồng hồ. */
    fun build(ctx: Context, screen: Bitmap, faceId: String, compact: Boolean = false, col: BandColors = BandColors.DAY): ByteArray {
        val png = if (compact) {
            val all = IntArray(screen.width * screen.height)
            screen.getPixels(all, 0, screen.width, 0, 0, screen.width, screen.height)
            PngIndexed.encode(all, screen.width, screen.height)
        } else {
            ByteArrayOutputStream().also { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        }
        val prevBmp = Bitmap.createScaledBitmap(screen, PREVIEW_W, PREVIEW_H, true)
        val px = IntArray(PREVIEW_W * PREVIEW_H)
        prevBmp.getPixels(px, 0, PREVIEW_W, 0, 0, PREVIEW_W, PREVIEW_H)
        prevBmp.recycle()
        val pngName = "turn_$faceId.png"
        val lua = ctx.assets.open("face/main.lua").use { it.readBytes() }
            .toString(Charsets.UTF_8).replace("__TURN_PNG__", pngName)
            // Nền tối: đổi màu nền và màu giờ trong script (ban ngày giữ nguyên script gốc)
            .let { if (col.night) it.replace("0xF3EFE6", "0x%06X".format(col.mapBg and 0xFFFFFF)).replace("#202124", "#%06X".format(col.clock and 0xFFFFFF)) else it }
            .toByteArray(Charsets.UTF_8)
        return FacePacker.pack(
            faceId, "Chỉ Dẫn",
            listOf("lua/main.lua" to lua, "lua/$pngName" to png),
            FacePacker.encodeRle(px, PREVIEW_W, PREVIEW_H),
        )
    }
}
