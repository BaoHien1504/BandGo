package com.jun.bandnav

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale

class Prefs(ctx: Context) {
    private val app: Context = ctx.applicationContext
    private val sp: SharedPreferences = app.getSharedPreferences("bandnav", Context.MODE_PRIVATE)

    init { GoongUsage.init(app) }

    /** Đọc một khóa đã mã hóa (xem [Vault]). Không mở được thì coi như chưa có, để người dùng nhập lại. */
    private fun secret(name: String): String {
        val raw = sp.getString(name, "").orEmpty()
        return try { Vault.open(name, raw) } catch (e: Exception) {
            if (lost.add(name)) log("Không mở được khóa đã lưu, cần nhập lại: ${e.javaClass.simpleName}")
            ""
        }
    }

    /** Mã hóa khóa của bản cũ còn để chữ thường. Gọi một lần lúc mở app, ngoài luồng chính. */
    fun protectKeys() {
        val names = listOf("authKey", "goongKey", "vietmapKey") + sp.all.keys.filter { it.startsWith("key_") }
        val n = Vault.migrate(sp, names)
        if (n > 0) log("Đã mã hóa khóa lưu trong máy: $n")
    }

    /** Địa chỉ Bluetooth của band, ví dụ AA:BB:CC:DD:EE:FF */
    var deviceMac: String
        get() = sp.getString("mac", "").orEmpty()
        set(v) = sp.edit().putString("mac", v.trim().uppercase(Locale.ROOT)).apply()

    /**
     * Đổi sang band khác: cất khóa của band cũ, lấy lại khóa đã lưu của band mới (chưa có thì để trống).
     * @return true nếu đúng là đổi band.
     */
    fun switchBand(mac: String): Boolean {
        val to = mac.trim().uppercase(Locale.ROOT)
        val from = deviceMac
        if (to == from) return false
        if (from.isNotBlank()) {
            if (authKey.isNotBlank()) Vault.put(sp, "key_$from", authKey)
            authKey = secret("key_$to")
            // Mặt đồng hồ, pin đang nhớ là của band cũ
            userFaceId = null; lastNavFaceId = null; lastBandInfo = ""
        }
        deviceMac = to
        return true
    }

    /** Auth key 32 ký tự hex của band (lấy từ log Mi Fitness). Chỉ lưu trong máy. */
    var authKey: String
        get() = secret("authKey")
        set(v) = Vault.put(sp, "authKey", v.trim().removePrefix("0x").lowercase(Locale.ROOT))

    /** Hiện bước tiếp theo ngay khi Google Maps chuyển bước (không đợi tới mốc báo). */
    var showNextStep: Boolean
        get() = sp.getBoolean("showNextStep", true)
        set(v) = sp.edit().putBoolean("showNextStep", v).apply()

    /** Đang phát vị trí giả (chạy thử). Còn bật khi mở app nghĩa là lần trước bị tắt ngang. */
    var simOn: Boolean
        get() = sp.getBoolean("simOn", false)
        set(v) = sp.edit().putBoolean("simOn", v).apply()

    /** Chỗ đứng thật trước khi chạy thử (vĩ độ, kinh độ, lúc đo), chỉ lưu trong máy. */
    var simHome: Triple<Double, Double, Long>?
        get() = sp.getString("simHome", null)?.split(",")?.takeIf { it.size == 3 }?.let {
            Triple(it[0].toDoubleOrNull() ?: return null, it[1].toDoubleOrNull() ?: return null, it[2].toLongOrNull() ?: return null)
        }
        set(v) = sp.edit().putString("simHome", v?.let { "${it.first},${it.second},${it.third}" }).apply()

    /** Gửi lại khi còn ~100 m để khoảng cách trên band đúng hơn. */
    var updateNear: Boolean
        get() = sp.getBoolean("updateNear", true)
        set(v) = sp.edit().putBoolean("updateNear", v).apply()

    /** Mốc báo trước đổi theo tốc độ (nhanh báo sớm, chậm báo muộn). */
    var adaptiveAlert: Boolean
        get() = sp.getBoolean("adaptiveAlert", true)
        set(v) = sp.edit().putBoolean("adaptiveAlert", v).apply()

    /** Còn xa ngã rẽ: cứ qua mỗi mốc này (m) thì cập nhật band; 0 = tắt. Bản cũ chỉ có bật / tắt ("kmUpdates"). */
    var farStep: Int
        get() = sp.getInt("farStep", if (sp.getBoolean("kmUpdates", true)) 500 else 0)
        set(v) = sp.edit().putInt("farStep", v).apply()

    /** Tần suất cập nhật (xem [UpdateRate]). Chưa chọn thì suy từ hai mục của bản cũ: [farStep] và [updateNear]. */
    var updateMode: Int
        get() = sp.getInt("updateMode", UpdateRate.fromOld(farStep, updateNear)).coerceIn(0, 3)
        set(v) {
            // Lần đầu mở "Tự chọn": bắt đầu từ mức quen thuộc, không lấy số của bản cũ
            val fresh = v == UpdateRate.CUSTOM && updateMode != v && !sp.contains("nearStep")
            sp.edit().putInt("updateMode", v).apply { if (fresh) { putInt("farStep", 500); putInt("nearStep", 100) } }.apply()
        }
    /** Mức "Tự chọn": từ 500 m trở vào, qua mỗi mốc này (m) thì cập nhật; 0 = tắt. */
    var nearStep: Int
        get() = sp.getInt("nearStep", if (updateNear) UpdateRate.ONLY_100 else 0)
        set(v) = sp.edit().putInt("nearStep", v).apply()
    val updatePlan: UpdateRate.Plan get() = UpdateRate.plan(updateMode, farStep, nearStep)

    /** Ảnh band dạng PNG bảng màu 256 màu (nhẹ hơn ~3 lần). */
    var compactImage: Boolean
        get() = sp.getBoolean("compactImage", true)
        set(v) = sp.edit().putBoolean("compactImage", v).apply()

    /** Đã đi hết trình cài đặt lần đầu. Người dùng cũ (đã có band + khóa) coi như đã xong. */
    var setupDone: Boolean
        get() = sp.getBoolean("setupDone", deviceMac.isNotBlank() && authKey.length >= 32)
        set(v) = sp.edit().putBoolean("setupDone", v).apply()

    /** Khóa REST API của Goong (goong.io) để tính lộ trình xe máy. Chỉ lưu trong máy. */
    var goongKey: String
        get() = secret("goongKey")
        set(v) = Vault.put(sp, "goongKey", v.trim())

    /** API Key của Vietmap (maps.vietmap.vn) cho đường xe máy. Chỉ lưu trong máy. */
    var vietmapKey: String
        get() = secret("vietmapKey")
        set(v) = Vault.put(sp, "vietmapKey", v.trim())

    /** Dịch vụ chỉ đường xe máy đã chọn (MotoProvider.id), rỗng = tự chọn (Vietmap trước). */
    var motoProvider: String
        get() = sp.getString("motoProvider", "").orEmpty()
        set(v) = sp.edit().putString("motoProvider", v).apply()

    val routeKeys: RouteKeys get() = RouteKeys(vietmapKey, goongKey, motoProvider)

    /** Phương tiện mặc định khi tự tìm đường: "bike" (xe máy) hoặc "car". */
    var vehicle: String
        get() = sp.getString("vehicle", "bike").orEmpty()
        set(v) = sp.edit().putString("vehicle", v).apply()

    /** Điểm đến gần đây (JSON: [{n, a, lat, lon}]), mới nhất đầu tiên. */
    var recentPlaces: String
        get() = sp.getString("recentPlaces", "[]").orEmpty()
        set(v) = sp.edit().putString("recentPlaces", v).apply()

    /** Nơi người dùng tự lưu (JSON, xem [Saved]). */
    var savedPlaces: String
        get() = sp.getString("savedPlaces", "[]").orEmpty()
        set(v) = sp.edit().putString("savedPlaces", v).apply()

    /** Thẻ đang chọn ở Trang chính: "saved", "recent", trống = tự chọn. */
    var placeTab: String
        get() = sp.getString("placeTab", "").orEmpty()
        set(v) = sp.edit().putString("placeTab", v).apply()

    /** Lúc Google Maps hết dẫn đường mà chưa tới nơi (ms), 0 nếu đang dẫn đường. Quá 3 phút thì bỏ lộ trình. */
    var tripEndedAt: Long
        get() = sp.getLong("tripEndedAt", 0L)
        set(v) = sp.edit().putLong("tripEndedAt", v).apply()

    /** Lộ trình chuyến đang đi (TripRoute.encode), rỗng nếu chưa có. */
    var trip: String
        get() = sp.getString("trip", "").orEmpty()
        set(v) = sp.edit().putString("trip", v).apply()

    /** Mặt dẫn đường vừa gửi lên band. */
    var lastNavFaceId: String?
        get() = sp.getString("lastNavFaceId", null)
        set(v) = sp.edit().putString("lastNavFaceId", v).apply()

    /** Mặt đồng hồ người dùng đang dùng trước khi dẫn đường (để trả lại). */
    var userFaceId: String?
        get() = sp.getString("userFaceId", null)
        set(v) = sp.edit().putString("userFaceId", v).apply()

    var bandName: String
        get() = sp.getString("bandName", "").orEmpty()
        set(v) = sp.edit().putString("bandName", v).apply()

    /** Kết quả lần kiểm tra kết nối gần nhất, dạng "model|firmware|pin|giao thức|thời điểm". */
    var lastBandInfo: String
        get() = sp.getString("lastInfo", "").orEmpty()
        set(v) = sp.edit().putString("lastInfo", v).apply()

    /** Gợi ý sửa lỗi Mi Fitness không đồng bộ trên trang chính: 0 chưa gửi gì lên band, 1 đang hiện, 2 đã ẩn hẳn. */
    var syncTip: Int
        get() = sp.getInt("syncTip", 0)
        set(v) = sp.edit().putInt("syncTip", v).apply()

    /** Đã ghi nhật ký là quyền đọc thông báo đang bật; về false khi mở app mà thấy quyền đã tắt. */
    var listenerOn: Boolean
        get() = sp.getBoolean("listenerOn", false)
        set(v) = sp.edit().putBoolean("listenerOn", v).apply()

    /** Ngôn ngữ: 0 theo máy, 1 tiếng Việt, 2 English (xem [I18n]). */
    var language: Int
        get() = sp.getInt("language", I18n.SYSTEM)
        set(v) = sp.edit().putInt("language", v).apply()

    /** Giao diện app: 0 theo máy, 1 sáng, 2 tối (xem ui.AppTheme). */
    var appTheme: Int
        get() = sp.getInt("appTheme", 0)
        set(v) = sp.edit().putInt("appTheme", v).apply()

    /** Màn hình band: 0 tự động (tối khi mặt trời lặn), 1 sáng, 2 tối. */
    var bandTheme: Int
        get() = sp.getInt("bandTheme", 0)
        set(v) = sp.edit().putInt("bandTheme", v).apply()

    /** Hiện biển giới hạn tốc độ, chung cho app và band. Bản trước chỉnh riêng từng bên: bật bên nào thì coi là bật. */
    var showSpeed: Boolean
        get() = sp.getBoolean("showSpeed", sp.getBoolean("appSpeed", true) || sp.getBoolean("bandSpeed", true))
        set(v) = sp.edit().putBoolean("showSpeed", v).apply()

    /** Báo camera phạt nguội, chung cho app và band. */
    var showCam: Boolean
        get() = sp.getBoolean("showCam", sp.getBoolean("appCam", true) || sp.getBoolean("bandCam", true))
        set(v) = sp.edit().putBoolean("showCam", v).apply()

    /** Báo rẽ bằng lệnh rung gửi thẳng tới band, không qua thông báo (thông báo thì Mi Fitness hiện chữ lên band). */
    var directBuzz: Boolean
        get() = sp.getBoolean("directBuzz", true)
        set(v) = sp.edit().putBoolean("directBuzz", v).apply()

    /** Số nhịp rung khi sắp rẽ, 1–3 (chỉ khi [directBuzz]). */
    var turnPulses: Int
        get() = sp.getInt("turnPulses", 1).coerceIn(1, 3)
        set(v) = sp.edit().putInt("turnPulses", v).apply()

    /** Số nhịp rung khi báo camera, 1–3 (chỉ khi [directBuzz]). */
    var camPulses: Int
        get() = sp.getInt("camPulses", 1).coerceIn(1, 3)
        set(v) = sp.edit().putInt("camPulses", v).apply()


    /** Báo khi có bản mới (xem [Updates]). */
    var updateOn: Boolean
        get() = sp.getBoolean("updateOn", true)
        set(v) = sp.edit().putBoolean("updateOn", v).apply()

    /** Lần hỏi gần nhất (ms), và lần đó có xong không. */
    var updateAt: Long
        get() = sp.getLong("updateAt", 0L)
        set(v) = sp.edit().putLong("updateAt", v).apply()
    var updateOk: Boolean
        get() = sp.getBoolean("updateOk", false)
        set(v) = sp.edit().putBoolean("updateOk", v).apply()
    var updateJson: String
        get() = sp.getString("updateJson", "").orEmpty()
        set(v) = sp.edit().putString("updateJson", v).apply()

    /** Bản đã bấm ✕, không báo nữa; và bản đã tự hiện bảng một lần. */
    var updateHidden: String
        get() = sp.getString("updateHidden", "").orEmpty()
        set(v) = sp.edit().putString("updateHidden", v).apply()
    var updateShown: String
        get() = sp.getString("updateShown", "").orEmpty()
        set(v) = sp.edit().remove("updateLater").putString("updateShown", v).apply()

    /** Báo trước bao nhiêu mét. */
    var alertMeters: Int
        get() = sp.getInt("alert", 300)
        set(v) = sp.edit().putInt("alert", v.coerceIn(50, 2000)).apply()

    /** Kiểu màn hình khi tắt ảnh bản đồ: xem HudFace.ARROW / DIAGRAM. */
    var hudStyle: Int
        get() = sp.getInt("hudStyle", 0)
        set(v) = sp.edit().putInt("hudStyle", v).apply()

    var sendImage: Boolean
        get() = sp.getBoolean("img", true)
        set(v) = sp.edit().putBoolean("img", v).apply()

    var enabled: Boolean
        get() = sp.getBoolean("on", true)
        set(v) = sp.edit().putBoolean("on", v).apply()

    /** Ghi một dòng nhật ký (xem [LogStore]). */
    fun log(msg: String) = LogStore.add(app, msg)

    private companion object {
        /** Khóa đã báo không mở được, để không ghi nhật ký lặp lại. */
        val lost: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    }
}
