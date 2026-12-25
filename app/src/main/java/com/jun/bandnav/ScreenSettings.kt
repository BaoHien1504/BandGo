package com.jun.bandnav

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import com.jun.bandnav.ui.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import com.jun.bandnav.ui.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jun.bandnav.band.KeyExtractor
import com.jun.bandnav.band.XiaomiCrypto
import com.jun.bandnav.ui.C
import com.jun.bandnav.ui.Card
import com.jun.bandnav.ui.Divider
import com.jun.bandnav.ui.ScreenTitle
import com.jun.bandnav.ui.SectionLabel
import com.jun.bandnav.ui.SettingRow
import com.jun.bandnav.ui.SwitchRow

// Cài đặt: trang chính, Band, Nâng cao, nhập khóa.

@Composable
internal fun MainActivity.SettingsScreen() {
    val page = settingsPage.intValue
    BackHandler(enabled = page != 0 && sheet.value == null) { settingsPage.intValue = 0 }
    // Mỗi trang có vị trí cuộn riêng
    androidx.compose.runtime.key(page) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            when (page) {
                1 -> BandSettings()
                2 -> AdvancedSettings()
                else -> MainSettings()
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
internal fun MainActivity.SubTitle(text: String) {
    com.jun.bandnav.ui.BackTitle(text) { settingsPage.intValue = 0 }
}

internal fun MainActivity.bandStatus(): String {
    if (prefs.deviceMac.isBlank()) return "Chưa chọn band"
    return when (val st = linkState.value) {
        LinkState.Idle -> "Chỉ kết nối khi cần" + (prefs.lastBandInfo.split("|").getOrNull(2)?.ifBlank { null }?.let { " · pin $it%" } ?: "")
        LinkState.Running -> "Đang kết nối…"
        is LinkState.Error -> "Chưa kết nối được"
        is LinkState.Ok -> "Đã kết nối" + (st.info.battery?.let { " · pin $it%" } ?: "")
    }
}

@Composable
internal fun MainActivity.MainSettings() {
    resumeTick.intValue
    prefsTick.intValue
    var sendImage by remember { mutableStateOf(prefs.sendImage) }
    ScreenTitle("Cài đặt")
    SectionLabel("Band")
    Card {
        SettingRow(Icons.Rounded.Watch, if (prefs.deviceMac.isBlank()) "Band" else shortBandName(), sub = bandStatus()) { settingsPage.intValue = 1 }
        Divider(54.dp)
        SwitchRow(Icons.Rounded.Map, "Ảnh bản đồ trên band", "Tắt thì hiện HUD, gọn và dễ liếc nhìn", sendImage) { sendImage = it; prefs.sendImage = it }
        Divider(54.dp)
        // Bật ảnh bản đồ vẫn có lúc dùng HUD: chưa tải được bản đồ
        SettingRow(Icons.Rounded.Dashboard, "Kiểu HUD", sub = if (sendImage) "Dùng khi không có bản đồ" else null, value = HUD_STYLES[prefs.hudStyle.coerceIn(0, 1)]) { sheet.value = Sheet.HUD }
    }
    SectionLabel("Dẫn đường")
    Card {
        SettingRow(Icons.Rounded.Navigation, "Dịch vụ bản đồ", value = prefs.routeKeys.motoOrder().firstOrNull()?.label ?: "Miễn phí") { sheet.value = Sheet.MOTO }
        Divider(54.dp)
        SettingRow(Icons.Rounded.Notifications, "Báo trước", value = alertText()) { sheet.value = Sheet.ALERT }
        Divider(54.dp)
        SettingRow(Icons.Rounded.WarningAmber, "Tốc độ và camera", value = signsText()) { sheet.value = Sheet.SIGNS }
    }
    SectionLabel("Ứng dụng")
    Card {
        SettingRow(Icons.Rounded.Contrast, "Giao diện", value = APP_THEMES[appTheme.intValue.coerceIn(0, 2)]) { sheet.value = Sheet.THEME }
        Divider(54.dp)
        SettingRow(Icons.Rounded.Language, "Ngôn ngữ", value = I18n.NAMES[prefs.language.coerceIn(0, 2)]) { sheet.value = Sheet.LANG }
        Divider(54.dp)
        var updates by remember { mutableStateOf(prefs.updateOn) }
        SwitchRow(Icons.Rounded.Download, "Báo khi có bản mới", "Hỏi GitHub mỗi ngày một lần", updates) { updates = it; prefs.updateOn = it; refreshUpdate() }
        CheckNowRow()
        Divider(54.dp)
        SettingRow(Icons.Rounded.Tune, "Nâng cao") { settingsPage.intValue = 2 }
        Divider(54.dp)
        SettingRow(Icons.Rounded.Info, "Giới thiệu và quyền riêng tư") { sheet.value = Sheet.ABOUT }
    }
    val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { null }
    Text(
        "BandGo${ver?.let { " $it" } ?: ""}\nBản đồ và icon: © OpenStreetMap contributors (openstreetmap.org/copyright)",
        color = C.Dim, fontSize = 12.sp, lineHeight = 17.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp),
    )
}

/** Dưới công tắc "Báo khi có bản mới": kết quả lần hỏi gần nhất và nút hỏi ngay. Tắt công tắc vẫn bấm được. */
@Composable
private fun MainActivity.CheckNowRow() {
    resumeTick.intValue
    newVersion.value // lần tự hỏi lúc mở app vừa xong thì vẽ lại
    var busy by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf<Updates.Answer?>(null) }
    val found = if (busy) null else Updates.saved(prefs, appVersion)
    val (text, color) = when {
        busy -> "Đang hỏi GitHub…" to C.Dim
        answer == Updates.Answer.FAILED -> "Không kết nối được, thử lại nhé" to C.Red
        answer == Updates.Answer.PENDING -> "Bản mới sắp tải được, thử lại sau vài phút" to C.Dim
        found != null -> "Có bản ${found.version}" to C.Accent
        answer == Updates.Answer.LATEST -> "Đã là bản mới nhất" to C.Green
        else -> Updates.lastText(prefs.updateAt, prefs.updateOk) to C.Dim
    }
    val retry = answer == Updates.Answer.FAILED || answer == Updates.Answer.PENDING
    val see = found != null && !retry
    Row(Modifier.fillMaxWidth().padding(start = 54.dp, end = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = color, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
        Spacer(Modifier.width(12.dp))
        Row(
            Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(18.dp)).background(C.Card2)
                .clickable(enabled = !busy, role = Role.Button) {
                    if (see) { sheet.value = Sheet.UPDATE; return@clickable }
                    busy = true
                    Thread {
                        val a = Updates.ask(prefs, appVersion)
                        runOnUiThread { busy = false; answer = a; newVersion.value = Updates.toShow(prefs, appVersion) }
                    }.start()
                }.padding(horizontal = 14.dp, vertical = 9.dp),
        ) {
            Text(if (busy) "Đang kiểm tra…" else if (see) "Xem" else if (retry) "Thử lại" else "Kiểm tra ngay",
                color = if (busy) C.Dim else C.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
internal fun MainActivity.BandSettings() {
    resumeTick.intValue
    prefsTick.intValue
    var showKey by remember { mutableStateOf(false) }
    val state = linkState.value
    SubTitle("Band")
    SectionLabel("Thiết bị")
    Card {
        SettingRow(Icons.Rounded.Watch, prefs.bandName.ifBlank { "Chưa chọn band" }, sub = bandStatus())
        Divider(54.dp)
        SettingRow(
            Icons.Rounded.WifiTethering, "Kiểm tra kết nối", sub = (state as? LinkState.Error)?.message,
            value = when (state) { LinkState.Idle -> null; LinkState.Running -> "Đang thử…"; is LinkState.Ok -> "Kết nối được"; is LinkState.Error -> "Lỗi" },
            valueColor = if (state is LinkState.Error) C.Orange else C.Dim,
        ) { runTest() }
        Divider(54.dp)
        SettingRow(Icons.Rounded.Refresh, "Mi Fitness không đồng bộ?", sub = "Xem cách sửa") { sheet.value = Sheet.SYNC }
        Divider(54.dp)
        SettingRow(Icons.Rounded.SwapHoriz, "Đổi band") { wizardStep.value = 1 }
        Divider(54.dp)
        SettingRow(
            Icons.Rounded.Key, "Khóa band",
            value = if (keyValid()) "••••" + prefs.authKey.takeLast(4) else "Chưa có", valueColor = if (keyValid()) C.Dim else C.Orange,
        ) { showKey = true }
    }
    SectionLabel("Mặt đồng hồ")
    Card {
        SettingRow(Icons.Rounded.Restore, "Trả lại mặt đồng hồ cũ", sub = "Xóa các mặt dẫn đường còn trên band") { if (!faceBusy.value) restoreFace() }
    }
    if (showKey) KeyDialog(onDismiss = { showKey = false }) { prefs.authKey = it; showKey = false; linkState.value = LinkState.Idle; prefsTick.intValue++ }
}

@Composable
internal fun MainActivity.AdvancedSettings() {
    var compact by remember { mutableStateOf(prefs.compactImage) }
    prefsTick.intValue
    var near by remember { mutableStateOf(prefs.updateNear) }
    var nextStep by remember { mutableStateOf(prefs.showNextStep) }
    SubTitle("Nâng cao")
    SectionLabel("Gửi lên band")
    Card {
        SwitchRow(Icons.Rounded.Compress, "Ảnh nhẹ (256 màu)", "Gửi nhanh hơn. Tắt nếu band hiện ảnh lỗi", compact) { compact = it; prefs.compactImage = it }
        Divider(54.dp)
        SettingRow(Icons.Rounded.Refresh, "Cập nhật khi còn xa", sub = "Đổi số km trên band, không rung", value = farText(prefs.farStep)) { sheet.value = Sheet.FAR }
        Divider(54.dp)
        SwitchRow(Icons.Rounded.Refresh, "Cập nhật khi còn ~100m", "Khoảng cách trên band đúng hơn", near) { near = it; prefs.updateNear = it }
        Divider(54.dp)
        SwitchRow(Icons.Rounded.SkipNext, "Luôn hiện bước tiếp theo", "Đổi ngay khi qua một ngã rẽ, không đợi mốc báo", nextStep) { nextStep = it; prefs.showNextStep = it }
    }
    SectionLabel("Khác")
    Card {
        SettingRow(Icons.Rounded.AutoStories, "Quyền và hướng dẫn cài đặt", sub = "Xem lại các bước lúc mới cài") { wizardStep.value = 0 }
    }
}

@Composable
internal fun MainActivity.KeyDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(prefs.authKey) }
    var typing by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var scanMsg by remember { mutableStateOf<String?>(null) }
    var scanOk by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<KeyExtractor.Candidate>>(emptyList()) }
    val valid = XiaomiCrypto.parseKey(text) != null

    val picker = rememberLauncherForActivityResult(OpenBandLog()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scanning = true; scanMsg = "Đang đọc file log…"; scanOk = false; candidates = emptyList()
        Thread {
            val result = try {
                contentResolver.openInputStream(uri)?.use { KeyExtractor.extract(it) }
                    ?: throw IllegalStateException("Không mở được file")
            } catch (e: Exception) {
                runOnUiThread { scanning = false; scanMsg = "Lỗi đọc file: ${e.message}" }
                return@Thread
            }
            runOnUiThread {
                scanning = false
                when {
                    result.isEmpty() -> scanMsg = "Không thấy khóa trong file này. Tắt rồi bật Bluetooth để band kết nối lại với Mi Fitness, sau đó lấy file log lần nữa."
                    result.size == 1 -> {
                        text = result[0].key; scanOk = true
                        scanMsg = "Đã tìm thấy khóa" + (result[0].deviceName?.let { " của $it" } ?: "")
                        prefs.log("✓ Tìm thấy auth key trong log Mi Fitness (${result[0].deviceName ?: "?"})")
                    }
                    else -> { candidates = result; scanMsg = "Có ${result.size} khóa, chọn khóa của band:" }
                }
            }
        }.start()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card,
        title = { Text("Khóa band", color = C.Text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                // Cách 1: chọn file log
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Accent.copy(alpha = 0.14f))
                        .clickable(enabled = !scanning) { picker.launch(arrayOf("*/*")) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.FolderZip, null, tint = C.Accent)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Chọn file log Mi Fitness", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("File .zip hoặc .log, app tự tìm khóa", color = C.Dim, fontSize = 12.sp)
                    }
                    if (scanning) androidx.compose.material3.CircularProgressIndicator(color = C.Accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                }
                scanMsg?.let {
                    Text(it, color = if (scanOk) C.Green else C.Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
                }
                for (c in candidates) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (text == c.key) C.Green.copy(alpha = 0.15f) else C.Card2)
                            .clickable { text = c.key; scanOk = true }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(c.deviceName ?: c.model ?: "Thiết bị không rõ tên", color = C.Text, fontSize = 14.sp)
                            Text("••••" + c.key.takeLast(4) + " · gặp ${c.count} lần" + (c.lastSeen?.let { " · $it" } ?: ""), color = C.Dim, fontSize = 12.sp)
                        }
                    }
                }
                Text(
                    "Xuất log: Mi Fitness → Hồ sơ → Giới thiệu ứng dụng này → bấm logo 10 lần → OK. File nằm trong Download/wearablelog. Nên tắt/bật Bluetooth trước để log có khóa.",
                    color = C.Faint, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp, bottom = 12.dp),
                )

                // Cách 2: nhập tay
                Text("Hoặc nhập tay (32 ký tự 0–9, a–f):", color = C.Dim, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.trim(); scanOk = false },
                    singleLine = true,
                    isError = text.isNotEmpty() && !valid,
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = C.Text),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                    // Không gõ thì chỉ hiện 4 ký tự cuối
                    visualTransformation = keyMask(typing),
                    modifier = Modifier.onFocusChanged { typing = it.isFocused },
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.Accent, unfocusedBorderColor = C.Line),
                    supportingText = { Text("${text.removePrefix("0x").length}/32", color = if (valid) C.Green else C.Dim) },
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }, enabled = valid) { Text("Lưu") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy", color = C.Dim) } },
    )
}
