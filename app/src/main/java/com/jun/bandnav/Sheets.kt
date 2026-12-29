package com.jun.bandnav

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material.icons.rounded.Key
import com.jun.bandnav.ui.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import com.jun.bandnav.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jun.bandnav.band.BandBuzz
import com.jun.bandnav.ui.C
import com.jun.bandnav.ui.Divider

// Các bảng trượt từ dưới lên: báo trước, dịch vụ bản đồ, API Key, giao diện.

internal enum class Sheet { ALERT, BUZZ, VIETMAP, GOONG, MOTO, THEME, FAR, LOG_DAYS, PREVIEW, SYNC, LANG, SIGNS, HUD, ABOUT, UPDATE, SAVE, EXPORT, IMPORT }

/** Trang của Goong hướng dẫn tạo API Key. */
internal fun MainActivity.openGoongHelp() {
    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://docs.goong.io/help/"))) } catch (e: Exception) {
        Toast.makeText(this, "Không mở được trình duyệt".tr(), Toast.LENGTH_SHORT).show()
    }
}

internal fun MainActivity.saveGoongKey(k: String) {
    if (k == prefs.goongKey) return
    prefs.goongKey = k
    prefs.log(if (k.isBlank()) "Đã tắt Dẫn đường Goong" else "Đã lưu API Key Goong")
    faceRetry.value = null
    faceMsg.value = if (k.isBlank()) "✓ Đã tắt Dẫn đường Goong" else "✓ Đã lưu API Key Goong"
    prefsTick.intValue++
}

@Composable
internal fun MainActivity.GoongBenefits(row: Modifier, divider: Boolean) {
    listOf(
        "Đường xe máy chuẩn hơn" to "Dữ liệu đường xe máy, hẻm và đường cấm ở Việt Nam",
        "Tìm địa điểm nhiều hơn" to "Quán, toà nhà, địa chỉ theo phường / tỉnh mới",
        "Tốn rất ít" to "Khoảng 300–500đ mỗi chuyến, trừ vào tài khoản Goong của bạn",
    ).forEach { (title, sub) ->
        Row(row) {
            Icon(Icons.Rounded.Check, null, tint = C.Green, modifier = Modifier.padding(top = 1.dp).size(18.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(sub, color = C.Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (divider) Divider()
    }
}

@Composable
internal fun MainActivity.GoongKeyField(key: String, onChange: (String) -> Unit) {
    Text("API Key", color = C.Dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
    KeyInput(key, onChange)
}

/** Đang gõ thì hiện đủ, còn lại chỉ hiện 4 ký tự cuối. */
internal fun keyMask(show: Boolean) = if (show) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.VisualTransformation { t ->
    androidx.compose.ui.text.input.TransformedText(
        androidx.compose.ui.text.AnnotatedString(t.text.mapIndexed { i, c -> if (i < t.text.length - 4) '•' else c }.joinToString("")),
        androidx.compose.ui.text.input.OffsetMapping.Identity,
    )
}

/** Ô nhập API Key: đang gõ thì hiện đủ, rời ô thì chỉ hiện 4 ký tự cuối. */
@Composable
internal fun MainActivity.KeyInput(key: String, onChange: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = key,
        onValueChange = { onChange(it.trim()) },
        singleLine = true,
        placeholder = { Text("Dán API Key của bạn", color = C.Dim, fontSize = 14.sp) },
        shape = RoundedCornerShape(14.dp),
        textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = C.Text),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.Accent, unfocusedBorderColor = C.Line),
        visualTransformation = keyMask(focused),
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
    )
}

/** Thử key trên luồng nền. [done] nhận null nếu dùng được, ngược lại là lỗi. */
internal fun MainActivity.testGoongKey(k: String, done: (String?) -> Unit) {
    Thread {
        val err = Router.testGoong(k)
        runOnUiThread { done(err) }
    }.start()
}

internal fun MainActivity.openWeb(url: String) {
    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) {
        Toast.makeText(this, "Không mở được trình duyệt".tr(), Toast.LENGTH_SHORT).show()
    }
}

@Composable
internal fun MainActivity.GoongSheet() {
    val saved = prefs.goongKey
    var ask by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf(saved) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    Text("Dẫn đường Goong", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text("Không bắt buộc. Tìm địa điểm và đường xe máy khi bạn chọn Goong, hoặc khi Vietmap không tìm được đường.", color = C.Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
    GoongBenefits(Modifier.fillMaxWidth().padding(vertical = 8.dp), divider = false)
    Spacer(Modifier.height(10.dp))
    GoongKeyField(key) { key = it; result = null }
    result?.let { Text(it, color = if (it.startsWith("✓")) C.Green else C.Red, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
    Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val can = key.isNotBlank() && !testing
        SheetButton(if (testing) "Đang kiểm tra…" else "Kiểm tra", C.Card2, can, Modifier.weight(1f)) {
            testing = true; result = null
            val k = key
            testGoongKey(k) { err -> testing = false; if (key == k) result = err?.let { "✗ $it" } ?: "✓ API Key dùng được" }
        }
        SheetButton("Lưu", C.Fill, key.isNotBlank(), Modifier.weight(1f)) { saveGoongKey(key); sheet.value = null }
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.Center) {
        Text("Cách lấy API Key Goong", color = C.Accent, fontSize = 14.sp, modifier = Modifier.clickable { openGoongHelp() }.padding(10.dp))
        if (saved.isNotBlank()) Text("Xóa API Key", color = C.Red, fontSize = 14.sp, modifier = Modifier.clickable { ask = true }.padding(10.dp))
    }
    if (ask) ConfirmDialog("Xóa API Key Goong?", "Muốn dùng lại Goong thì phải dán API Key lần nữa.", "Xóa", { ask = false }) { saveGoongKey(""); sheet.value = null }
}

internal fun MainActivity.saveVietmapKey(k: String) {
    if (k == prefs.vietmapKey) return
    prefs.vietmapKey = k
    prefs.log(if (k.isBlank()) "Đã xóa khóa Vietmap" else "Đã lưu API Key Vietmap")
    faceRetry.value = null
    faceMsg.value = if (k.isBlank()) "✓ Đã xóa API Key Vietmap" else "✓ Đã lưu. Xe máy dùng ${motoName()}"
    prefsTick.intValue++
}

internal fun MainActivity.motoName() = prefs.routeKeys.motoOrder().firstOrNull()?.label ?: "Valhalla"

@Composable
internal fun MainActivity.VietmapSheet() {
    val saved = prefs.vietmapKey
    var ask by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf(saved) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    Text("Dẫn đường Vietmap", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text(
        "Tìm địa điểm và đường dành riêng cho xe máy, có xét đường cấm theo giờ. Không bắt buộc. API Key chỉ lưu trong máy này.",
        color = C.Dim, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
    )
    GoongKeyField(key) { key = it; result = null }
    result?.let { Text(it, color = if (it.startsWith("✓")) C.Green else C.Red, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
    Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val can = key.isNotBlank() && !testing
        SheetButton(if (testing) "Đang kiểm tra…" else "Kiểm tra", C.Card2, can, Modifier.weight(1f)) {
            testing = true; result = null
            val k = key
            Thread {
                val err = Router.testVietmap(k)
                runOnUiThread { testing = false; if (key == k) result = err?.let { "✗ $it" } ?: "✓ API Key dùng được" }
            }.start()
        }
        SheetButton("Lưu", C.Fill, key.isNotBlank(), Modifier.weight(1f)) { saveVietmapKey(key); sheet.value = null }
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.Center) {
        Text("Lấy API Key Vietmap", color = C.Accent, fontSize = 14.sp, modifier = Modifier.clickable {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://maps.vietmap.vn/"))) } catch (e: Exception) {
                Toast.makeText(this@VietmapSheet, "Không mở được trình duyệt".tr(), Toast.LENGTH_SHORT).show()
            }
        }.padding(10.dp))
        if (saved.isNotBlank()) Text("Xóa API Key", color = C.Red, fontSize = 14.sp, modifier = Modifier.clickable { ask = true }.padding(10.dp))
    }
    if (ask) ConfirmDialog("Xóa API Key Vietmap?", "Muốn dùng lại Vietmap thì phải dán API Key lần nữa.", "Xóa", { ask = false }) { saveVietmapKey(""); sheet.value = null }
}

@Composable
internal fun MainActivity.MotoSheet() {
    val order = prefs.routeKeys.motoOrder()
    Text("Dịch vụ bản đồ", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text(
        if (order.isEmpty()) "Chưa có API Key nào nên app dùng Valhalla miễn phí, chất lượng thấp hơn. Nhập API Key Vietmap hoặc Goong để có thêm lựa chọn."
        else "Dùng để tìm địa điểm và chỉ đường xe máy. Chỉ đường bị lỗi thì app chuyển sang dịch vụ còn lại, rồi tới Valhalla miễn phí. Tìm địa điểm bị lỗi thì dùng dịch vụ miễn phí.",
        color = C.Dim, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
    )
    for (p in MotoProvider.entries.filter { it in order }) {
        AlertOption(p.label, if (p == MotoProvider.VIETMAP) "Có chế độ xe máy riêng" else "Trừ vào tài khoản Goong mỗi lần tìm", p == order.first()) {
            prefs.motoProvider = p.id
            prefs.log("Đã chọn ${p.label} để tìm địa điểm và chỉ đường xe máy")
            prefsTick.intValue++; sheet.value = null
        }
    }
    Text("API Key", color = C.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
    KeyRow("Vietmap", "Đường xe máy tốt hơn bản miễn phí", prefs.vietmapKey) { sheet.value = Sheet.VIETMAP }
    Divider()
    KeyRow("Goong", "Tìm địa điểm đầy đủ hơn", prefs.goongKey) { sheet.value = Sheet.GOONG }
}

/** Một dòng API Key trong bảng Dịch vụ bản đồ: chưa có thì nói lợi ích, có rồi thì hiện 4 ký tự cuối. */
@Composable
private fun KeyRow(name: String, why: String, key: String, onClick: () -> Unit) {
    val has = key.isNotBlank()
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(if (has) "••••" + key.takeLast(4) else why, color = C.Dim, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Text(if (has) "Sửa" else "Nhập", color = C.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp))
    }
}

/** Bản mới có gì, và nút mở trình duyệt để tải. */
@Composable
internal fun MainActivity.UpdateSheet() {
    val n = remember { Updates.saved(prefs, appVersion) } ?: return
    var full by remember { mutableStateOf(updateFull) }
    val mb = "%.1f".format(java.util.Locale.ROOT, n.mb).replace('.', ',')
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AppLogo(46.dp)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text("Có bản BandGo ${n.version}", color = C.Text, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold)
            Text(if (full) "Bạn đang dùng $appVersion · tải $mb MB" else "$mb MB · cài đè, giữ cài đặt", color = C.Dim, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
        }
        if (!full) Box(
            Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable { full = true }.padding(start = 10.dp, end = 4.dp),
            contentAlignment = Alignment.Center,
        ) { Text("Có gì mới", color = C.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
    }
    androidx.compose.animation.AnimatedVisibility(full) {
        Column(Modifier.padding(top = 12.dp)) {
            for (line in n.notes) Row(Modifier.padding(vertical = 4.dp)) {
                Text("•", color = C.Accent, fontSize = 15.sp, modifier = Modifier.width(16.dp))
                Text(line, color = C.Text, fontSize = 15.sp, lineHeight = 21.sp)
            }
            Text("Mở trình duyệt để tải từ GitHub, rồi mở file để cài đè. Cài đặt và khóa vẫn giữ nguyên.", color = C.Dim, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp))
        }
    }
    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetButton("Để sau", C.Card2, true, Modifier.weight(1f)) { sheet.value = null }
        SheetButton("Tải bản mới", C.Fill, true, Modifier.weight(1f)) { sheet.value = null; openWeb(n.url) }
    }
}

/** Giới thiệu: dữ liệu nào đi đâu, mã nguồn và giấy phép. */
@Composable
internal fun MainActivity.AboutSheet() {
    val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { null }
    Text("BandGo" + (ver?.let { " $it" } ?: ""), color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text("Phần mềm mã nguồn mở, giấy phép AGPL-3.0. Không thuộc Xiaomi hay Google.", color = C.Dim, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp))
    Text("Quyền riêng tư", color = C.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
    for (line in listOf(
        "BandGo không có máy chủ riêng, không quảng cáo, không theo dõi.",
        "Khi tìm đường, vị trí và nơi đến được gửi tới dịch vụ bản đồ bạn chọn (Vietmap, Goong) hoặc các dịch vụ miễn phí dùng dữ liệu OpenStreetMap.",
        "Khóa band, API Key, nơi đã lưu, nơi gần đây và nhật ký chỉ lưu trong điện thoại này.",
        "Nhật ký chỉ được gửi đi khi bạn tự bấm gửi.",
    )) Row(Modifier.padding(vertical = 4.dp)) {
        Text("•", color = C.Accent, fontSize = 14.sp, modifier = Modifier.width(16.dp))
        Text(line, color = C.Text, fontSize = 14.sp, lineHeight = 20.sp)
    }
    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetButton("Quyền riêng tư", C.Card2, true, Modifier.weight(1f)) { openWeb(Net.PRIVACY_URL) }
        SheetButton("Mã nguồn", C.Fill, true, Modifier.weight(1f)) { openWeb(Net.SOURCE_URL) }
    }
    Text("Giao thức band tham khảo Gadgetbridge (AGPL-3.0). Định dạng mặt đồng hồ theo vela-band-facekit (MIT). Dữ liệu bản đồ © OpenStreetMap contributors.", color = C.Dim, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 14.dp))
}

@Composable
internal fun MainActivity.LanguageSheet() {
    val now = prefs.language.coerceIn(0, 2)
    Text("Ngôn ngữ", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text(
        "Dùng cho app, màn hình band và nhật ký. Tên đường và địa điểm giữ nguyên tiếng Việt.",
        color = C.Dim, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
    )
    I18n.NAMES.forEachIndexed { i, name ->
        if (i > 0) Divider()
        AlertOption(name, null, now == i) {
            prefs.language = i; I18n.apply(applicationContext); prefsTick.intValue++; sheet.value = null
        }
    }
}

internal val HUD_STYLES = listOf("Mũi tên lớn", "Sơ đồ ngã rẽ")

/** Chọn kiểu màn hình band khi tắt ảnh bản đồ; bấm vào hình là chọn. */
@Composable
internal fun MainActivity.HudSheet() {
    var style by remember { mutableIntStateOf(prefs.hudStyle.coerceIn(0, 1)) }
    Text("Kiểu HUD", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text("Màn hình band khi tắt ảnh bản đồ hoặc chưa tải được bản đồ. Kiểu Mũi tên lớn chuyển nền xanh khi sắp rẽ.", color = C.Dim, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((k, name) in HUD_STYLES.withIndex()) {
            val on = style == k
            // Hình minh họa theo sáng/tối của app; band thật vẫn theo mục "Màn hình band"
            val img = remember(k, C.dark, I18n.english) {
                val g = Guidance(Maneuver.RIGHT, 300, "300m", "Hai Bà Trưng", NavFace.label(Maneuver.RIGHT), Maneuver.LEFT, null, "12 phút · 3,7km · Đến 13:51", thenStreet = "Lý Tự Trọng")
                NavFace.drawScreen(null, g, null, "13:39", if (C.dark) BandColors.NIGHT else BandColors.DAY, BandSigns(SpeedLimit(50, false), false), near = true, hudStyle = k).asImageBitmap()
            }
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(if (on) C.Accent.copy(alpha = 0.16f) else C.Card2)
                    .clickable { style = k; prefs.hudStyle = k; prefsTick.intValue++ }.padding(horizontal = 12.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                androidx.compose.foundation.Image(img, null, Modifier.size(119.dp, 170.dp).clip(RoundedCornerShape(20.dp)))
                Text(name, color = if (on) C.AccentText else C.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                Text(if (on) "Đang dùng" else "Chạm để chọn", color = C.Dim, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

internal fun MainActivity.signsText(): String {
    return if (prefs.showSpeed && prefs.showCam) "Bật" else if (prefs.showSpeed) "Tốc độ" else if (prefs.showCam) "Camera" else "Tắt"
}

/** Bật/tắt biển tốc độ và camera phạt nguội, chung cho app và band. */
@Composable
internal fun MainActivity.SignsSheet() {
    var tick by remember { mutableIntStateOf(0) }
    tick
    // Đang đi thì tải lại ngay, khỏi chờ chuyến sau
    fun changed() {
        tick++; prefsTick.intValue++
        if (SelfNav.active) TripStore.get(prefs)?.let { NavService.loadSigns(applicationContext, prefs, it) }
    }
    Text("Tốc độ và camera", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text("Dùng chung cho app và band.", color = C.Dim, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
    @Composable
    fun line(icon: android.graphics.Bitmap, title: String, sub: String, on: Boolean, set: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.foundation.Image(icon.asImageBitmap(), null, Modifier.size(36.dp))
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(title, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(sub, color = C.Dim, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
            }
            AppSwitch(on, title) { set(it); changed() }
        }
    }
    line(
        remember { SignArt.speedBitmap(108, SpeedLimit(50, false)) }, "Giới hạn tốc độ", "Theo loại xe của chuyến đi: xe máy hoặc ô tô",
        prefs.showSpeed, { prefs.showSpeed = it },
    )
    Divider()
    line(
        remember { SignArt.cameraBitmap(108) }, "Camera phạt nguội", "Báo suốt khi đi trên đường có thể có camera",
        prefs.showCam, { prefs.showCam = it },
    )
    Text(
        "Bản đồ chỉ để tham khảo, xin luôn chú ý biển báo trên đường.",
        color = C.Orange, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(C.Orange.copy(alpha = if (C.dark) 0.18f else 0.12f)).padding(horizontal = 12.dp, vertical = 10.dp),
    )
    Text(
        "Tốc độ lấy từ OpenStreetMap, chỗ thiếu thì tính theo luật, mức trong khu đông dân cư. Camera báo theo nguồn sưu tầm.",
        color = C.Dim, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp),
    )
}

@Composable
internal fun MainActivity.ThemeSheet() {
    var band by remember { mutableIntStateOf(prefs.bandTheme.coerceIn(0, 2)) }
    var sunset by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        sunset = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val l = try { engine.bestLocation(86_400_000L) } catch (e: Exception) { null }
            SunClock.sunsetText(l?.let { LatLon(it.latitude, it.longitude) })
        }
    }
    Text("Giao diện", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text("App trên điện thoại", color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
    Segments(APP_THEMES, appTheme.intValue.coerceIn(0, 2)) { prefs.appTheme = it; appTheme.intValue = it }
    Text("Màn hình band", color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 22.dp, bottom = 8.dp))
    Segments(BAND_THEMES, band) { prefs.bandTheme = it; band = it }
    Text(
        when (band) {
            1 -> "Luôn nền sáng, dễ đọc ngoài nắng."
            2 -> "Luôn nền tối, đỡ chói khi trời tối."
            else -> "Ban ngày nền sáng để dễ đọc ngoài nắng, trời tối thì chuyển nền tối cho đỡ chói." + (sunset?.let { " Hôm nay mặt trời lặn lúc $it." } ?: "")
        } + " Có hiệu lực từ lần gửi kế tiếp.",
        color = C.Dim, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp),
    )
}

internal fun MainActivity.alertText() = if (prefs.adaptiveAlert) "Theo tốc độ" else "${prefs.alertMeters}m"

@Composable
internal fun MainActivity.AlertSheet() {
    val adaptive = prefs.adaptiveAlert
    val meters = prefs.alertMeters
    Text("Báo trước ngã rẽ", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text("Band rung khi còn cách ngã rẽ chừng này.", color = C.Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
    AlertOption("Theo tốc độ", "Khoảng 24 giây trước ngã rẽ: 40km/h ≈ 250m. Đứng yên: ${meters}m", adaptive) {
        prefs.adaptiveAlert = true; prefsTick.intValue++; sheet.value = null
    }
    // Mốc riêng đã chọn ở bản cũ (100, 250, 400 m…) vẫn có trong danh sách
    val opts = (if (adaptive) listOf(150, 200, 300, 500) else listOf(150, 200, 300, 500, meters)).distinct().sorted()
    for (m in opts) {
        Divider()
        AlertOption("${m}m", null, !adaptive && meters == m) {
            prefs.adaptiveAlert = false; prefs.alertMeters = m; prefsTick.intValue++; sheet.value = null
        }
    }
}

private val PULSES = listOf("1 nhịp", "2 nhịp", "3 nhịp")

internal fun MainActivity.buzzText(): String {
    prefsTick.intValue
    val t = prefs.turnPulses
    val c = prefs.camPulses
    return when {
        !prefs.directBuzz -> "Qua thông báo"
        t == c || !prefs.showCam -> PULSES[t - 1]
        else -> "$t và $c nhịp"
    }
}

/** Rung thẳng tới band hay qua thông báo, số nhịp cho từng loại báo, và nút rung thử. */
@Composable
internal fun MainActivity.BuzzSheet() {
    var only by remember { mutableStateOf(prefs.directBuzz) }
    Text("Kiểu rung", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text("Mỗi loại một số nhịp, không nhìn vẫn phân biệt được.", color = C.Dim, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Chỉ rung", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(if (only) "Band rung, không hiện thông báo" else "Band rung và hiện thông báo qua Mi Fitness", color = C.Dim, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
        }
        AppSwitch(only, "Chỉ rung") { only = it; prefs.directBuzz = it; prefsTick.intValue++ }
    }
    if (!only) return
    // Đang rung thử một loại thì khóa cả hai nút: band chỉ nhận một kết nối mỗi lúc
    val testing = remember { mutableStateOf<String?>(null) }
    Divider()
    PulseGroup("Sắp rẽ", "Khi gần tới ngã rẽ", prefs.turnPulses, { prefs.turnPulses = it }, BandBuzz::turn, testing)
    Divider()
    PulseGroup("Camera phạt nguội", "Khi vào đường hoặc sắp tới nút có camera", prefs.camPulses, { prefs.camPulses = it }, BandBuzz::camera, testing)
}

/** Rung thử. Mất kết nối giữa lúc rung thì nối lại để bảo dừng (tối đa 3 lần), không thì band rung mãi. */
private fun MainActivity.tryBuzz(pattern: LongArray?, left: Int = 3, done: (String?) -> Unit) {
    com.jun.bandnav.band.BandLink.buzz(applicationContext, prefs.deviceMac, prefs.authKey, pattern, last = true, log = { prefs.log(it) }) { r ->
        val err = (r as? com.jun.bandnav.band.BandLink.Result.Error)?.message
        runOnUiThread {
            if (BandBuzz.needStop && left > 0) {
                prefs.log("Mất kết nối lúc band đang rung, nối lại để dừng (lần ${4 - left}/3)")
                android.os.Handler(mainLooper).postDelayed({ tryBuzz(null, left - 1) { e -> done(e ?: err) } }, 1000)
            } else done(err)
        }
    }
}

@Composable
private fun MainActivity.PulseGroup(title: String, sub: String, start: Int, set: (Int) -> Unit, pattern: (Int) -> LongArray, testing: MutableState<String?>) {
    var n by remember { mutableIntStateOf(start) }
    var msg by remember { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        // Hình của nhịp rung: vạch dài ngắn theo thời gian rung
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            pattern(n).filterIndexed { i, _ -> i % 2 == 0 }.forEach { ms ->
                Box(Modifier.width((ms / 15).toInt().coerceIn(16, 60).dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(C.Accent))
            }
        }
    }
    Text(sub, color = C.Dim, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
    Segments(PULSES, n - 1) { n = it + 1; set(n); prefsTick.intValue++ }
    val mine = testing.value == title
    Text(
        if (mine) "Đang gửi…" else "Rung thử", color = if (testing.value != null) C.Dim else C.Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clickable(enabled = testing.value == null) {
            testing.value = title; msg = null
            prefs.log("── Rung thử ──")
            tryBuzz(pattern(n)) { err -> testing.value = null; msg = err?.let { "✗ $it" } }
        }.padding(vertical = 12.dp),
    )
    msg?.let { Text(it, color = C.Red, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(bottom = 10.dp)) }
}

internal val RATE_NAMES = listOf("Tiết kiệm", "Vừa", "Dày", "Tự chọn")

/** Tần suất cập nhật: ba mức có sẵn, hoặc tự đặt cho đoạn còn xa và đoạn gần tới. */
@Composable
internal fun MainActivity.FarSheet() {
    prefsTick.intValue
    val mode = prefs.updateMode
    Text("Tần suất cập nhật", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text("Bao lâu thì đổi hình trên band, không rung. Lúc báo rẽ luôn được gửi trước.", color = C.Dim, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
    val subs = listOf(
        "Chỉ đổi khi có bước mới và lúc báo rẽ",
        // HUD ở mức này có thêm mốc riêng
        if (prefs.sendImage) "Còn xa: mỗi 500m. Gần tới: lúc báo rẽ và 100m" else "Còn xa: mỗi 500m. Gần tới: mỗi 100m và ở 50m",
        "Còn xa: mỗi 300m. Gần tới: 400, 200 và 100m. Tốn pin hơn",
        "Tự đặt cho từng đoạn",
    )
    RATE_NAMES.forEachIndexed { i, name ->
        if (i > 0) Divider()
        AlertOption(name, subs[i], mode == i) {
            prefs.updateMode = i; prefsTick.intValue++
            if (i != UpdateRate.CUSTOM) sheet.value = null
        }
    }
    if (mode != UpdateRate.CUSTOM) return
    Divider()
    val far = prefs.farStep
    val near = prefs.nearStep
    RateChips("Còn xa ngã rẽ", far, UpdateRate.FAR_OPTIONS) { prefs.farStep = it; prefsTick.intValue++ }
    // Mốc của bản cũ vẫn có trong danh sách khi đang dùng
    RateChips("Từ 500m trở vào", near, if (near == UpdateRate.ONLY_100) UpdateRate.NEAR_OPTIONS + near else UpdateRate.NEAR_OPTIONS) { prefs.nearStep = it; prefsTick.intValue++ }
    if (tooFast(near)) Text("Khá dày, band có thể không kịp. Khi đó app bỏ bớt lần cập nhật để ưu tiên báo rẽ.", color = C.Orange, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 12.dp))
}

private fun tooFast(step: Int) = step > 0 && UpdateRate.seconds(step) < 6

private fun rateEvery(step: Int): String? {
    if (step <= 0) return null
    val s = UpdateRate.seconds(step)
    fun n(x: Double) = "%.1f".format(java.util.Locale.ROOT, x).removeSuffix(".0").replace('.', ',')
    return if (s >= 120) "đi 40km/h: ${n(s / 60)} phút một lần" else "đi 40km/h: ${n(if (s < 10) s else Math.round(s).toDouble())} giây một lần"
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MainActivity.RateChips(title: String, value: Int, options: List<Int>, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        rateEvery(value)?.let { Text(it, color = if (tooFast(value)) C.Orange else C.Dim, fontSize = 12.sp) }
    }
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (m in options) {
            val on = m == value
            Box(
                Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(if (on) C.Fill else C.Card2)
                    .selectable(on, role = Role.RadioButton) { onPick(m) }.padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (m == 0) "Tắt" else if (m < 0) "Chỉ ở 100m" else SelfNavigator.distText(m), color = if (on) Color.White else C.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun MainActivity.AlertOption(title: String, sub: String?, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (sub != null) Text(sub, color = C.Dim, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
        if (selected) Icon(Icons.Rounded.Check, "Đang chọn", tint = C.Accent, modifier = Modifier.size(18.dp))
    }
}
