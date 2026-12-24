package com.jun.bandnav

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.AlertDialog
import com.jun.bandnav.ui.Icon
import androidx.compose.material3.IconButton
import com.jun.bandnav.ui.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jun.bandnav.band.KeyExtractor
import com.jun.bandnav.ui.C
import com.jun.bandnav.ui.Card
import com.jun.bandnav.ui.Divider

// Trình cài đặt lần đầu: quyền, chọn band, lấy khóa, dịch vụ bản đồ.

@Composable
internal fun MainActivity.SetupWizard(step: Int) {
    // Mở lại từ Cài đặt thì thoát ra được ở bước đầu
    BackHandler(enabled = step > 0 || prefs.setupDone) { wizardStep.value = if (step > 0) step - 1 else null }
    Column(Modifier.fillMaxSize().background(C.Bg)) {
        // Thanh tiến độ 4 bước
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in 0 until 4) {
                Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(if (i <= step) C.Accent else C.Line))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) {
                IconButton(onClick = { wizardStep.value = step - 1 }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Quay lại", tint = C.Dim) }
            } else Spacer(Modifier.width(12.dp).height(48.dp))
            Text("Bước ${step + 1}/4", color = C.Dim, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (prefs.setupDone) Text(
                "Đóng", color = C.Accent, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { wizardStep.value = null }.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        Box(Modifier.weight(1f)) {
            when (step) {
                0 -> PermissionStep()
                1 -> BandStep()
                2 -> KeyStep()
                else -> ServiceStep()
            }
        }
    }
}

@Composable
internal fun MainActivity.StepTitle(title: String, sub: String) {
    Text(title, color = C.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp))
    Text(sub, color = C.Dim, fontSize = 15.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp))
}

/** @param tag nhãn nhỏ cạnh tên quyền ("nên có", "tuỳ chọn"), null = bắt buộc. */
@Composable
internal fun MainActivity.CheckItem(title: String, sub: String, ok: Boolean, tag: String? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null && !ok) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ok) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(C.Green), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, "Đã cấp", tint = C.OnGreen, modifier = Modifier.size(16.dp))
            }
        } else {
            Box(Modifier.size(24.dp).clip(CircleShape).border(2.dp, if (tag == "tuỳ chọn") C.Faint else C.Orange, CircleShape))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                if (tag != null) Text(
                    tag, color = C.Dim, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(8.dp)).background(C.Card2).padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            Text(sub, color = C.Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
internal fun MainActivity.PermissionStep() {
    resumeTick.intValue
    var permTick by remember { mutableIntStateOf(0) }
    permTick
    var chaining by remember { mutableStateOf(false) }
    val tried = remember { HashSet<String>() }
    /** Đã xin ít nhất một lượt: quyền nào Android không cho hỏi nữa thì phải bật trong Cài đặt. */
    var asked by remember { mutableStateOf(false) }
    val runtimeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permTick++ }

    /** Xin lần lượt từng nhóm quyền còn thiếu; mỗi nhóm chỉ xin một lần trong một lượt bấm. */
    fun next(): Boolean {
        val missingRuntime = runtimePerms().filter { !has(it) }
        if (missingRuntime.isNotEmpty() && tried.add("runtime")) { runtimeLauncher.launch(missingRuntime.toTypedArray()); return true }
        if (Build.VERSION.SDK_INT >= 29 && has(Manifest.permission.ACCESS_FINE_LOCATION) && !hasBackgroundLocation() && tried.add("bg")) {
            if (Build.VERSION.SDK_INT >= 30) Toast.makeText(this, "Chọn \"Luôn cho phép\"".tr(), Toast.LENGTH_LONG).show()
            runtimeLauncher.launch(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION)); return true
        }
        return false
    }
    LaunchedEffect(permTick, resumeTick.intValue) {
        if (chaining && !next()) chaining = false
    }

    val fine = has(Manifest.permission.ACCESS_FINE_LOCATION)
    // "Đọc thông báo" chỉ cần khi dẫn đường bằng Google Maps nên không bắt cấp
    val all = fine && hasBackgroundLocation() && hasBluetooth() && hasPostNotif()
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            StepTitle("Cấp quyền cho app", "BandGo cần vài quyền để dẫn đường và gửi chỉ dẫn lên band.")
            Card {
                CheckItem("Vị trí", "Biết bạn đang ở đâu để dẫn đường", fine)
                Divider()
                CheckItem("Bluetooth", "Kết nối và gửi màn hình lên band", hasBluetooth())
                Divider()
                CheckItem("Vị trí khi chạy nền", "Vẫn dẫn đường khi tắt màn hình điện thoại", hasBackgroundLocation(), tag = "nên có")
                Divider()
                CheckItem("Hiện thông báo", "Band rung khi sắp rẽ, có nút Dừng khi dẫn đường", hasPostNotif(), tag = "nên có")
                Divider()
                CheckItem("Đọc thông báo", "Chỉ cần khi dẫn đường bằng Google Maps. Chạm để bật", isListenerEnabled(), tag = "tuỳ chọn") {
                    Toast.makeText(this@PermissionStep, "Bật \"BandGo\" trong danh sách rồi quay lại".tr(), Toast.LENGTH_LONG).show()
                    try { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } catch (e: Exception) {
                        Toast.makeText(this@PermissionStep, "Máy không mở được màn hình này".tr(), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            Text(
                "App mở lần lượt từng màn hình cấp quyền của Android, bạn chỉ cần bấm Cho phép. Với vị trí chạy nền, chọn \"Luôn cho phép\".",
                color = C.Dim, fontSize = 13.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 12.dp),
            )
        }
        Column(Modifier.padding(bottom = 20.dp)) {
            // Nói rõ vị trí đi đâu trước khi xin quyền
            Text("BandGo không có máy chủ riêng. Vị trí chỉ gửi tới dịch vụ bản đồ để tìm đường. Xem thêm", color = C.Dim, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(10.dp)).clickable { sheet.value = Sheet.ABOUT }.padding(horizontal = 8.dp, vertical = 8.dp))
            if (all) PrimaryButton("Tiếp") { wizardStep.value = 1 }
            else {
                val refused = asked && !chaining && buildList {
                    addAll(runtimePerms().filter { !has(it) })
                    if (Build.VERSION.SDK_INT >= 29 && fine && !hasBackgroundLocation()) add(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }.any { !shouldShowRequestPermissionRationale(it) }
                if (refused) {
                    Text("Android không cho hỏi lại quyền đã từ chối. Mở cài đặt, vào mục Quyền rồi bật.", color = C.Orange, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp))
                    PrimaryButton("Mở cài đặt quyền") { openAppSettings() }
                } else PrimaryButton("Cấp quyền còn thiếu") { tried.clear(); asked = true; chaining = true; if (!next()) chaining = false }
                Spacer(Modifier.height(10.dp))
                SecondaryButton(if (requiredPermsOk()) "Tiếp" else "Để sau") { wizardStep.value = 1 }
            }
        }
    }
}

@SuppressLint("MissingPermission")
internal fun MainActivity.bondedDevices(): List<Pair<String, String>> {
    val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter ?: return emptyList()
    return try {
        adapter.bondedDevices.map { (it.name ?: "?") to it.address }
            .sortedByDescending { (n, _) -> if (isXiaomiName(n)) 1 else 0 }
    } catch (e: SecurityException) { emptyList() }
}

internal fun MainActivity.isXiaomiName(n: String) = n.contains("Band", true) || n.contains("Xiaomi", true) || n.contains("Mi Smart", true)

@Composable
internal fun MainActivity.BandStep() {
    resumeTick.intValue
    var tick by remember { mutableIntStateOf(0) }
    tick
    var refused by remember { mutableStateOf(false) }
    val btLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        refused = !ok && Build.VERSION.SDK_INT >= 31 && !shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT); tick++
    }
    val devices = if (hasBluetooth()) bondedDevices() else emptyList()
    var selected by remember { mutableStateOf(prefs.deviceMac.ifBlank { null }) }
    if (selected == null) devices.firstOrNull { isXiaomiName(it.first) }?.let { selected = it.second }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            StepTitle("Chọn band của bạn", "Các thiết bị đã ghép Bluetooth với điện thoại. Band phải đang ghép với Mi Fitness.")
            if (!hasBluetooth()) {
                if (refused) {
                    Text("Android không cho hỏi lại quyền đã từ chối. Mở cài đặt, vào mục Quyền rồi bật.", color = C.Orange, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp))
                    PrimaryButton("Mở cài đặt quyền") { openAppSettings() }
                } else PrimaryButton("Cho phép Bluetooth") { if (Build.VERSION.SDK_INT >= 31) btLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) }
            } else if (devices.isEmpty()) {
                Text("Không thấy thiết bị nào. Mở Mi Fitness để band kết nối với điện thoại rồi quay lại.", color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 24.dp))
            } else Card {
                devices.forEachIndexed { i, (name, mac) ->
                    if (i > 0) Divider()
                    val sel = selected == mac
                    Row(
                        Modifier.fillMaxWidth().selectable(sel, role = androidx.compose.ui.semantics.Role.RadioButton) { selected = mac }.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(22.dp).clip(CircleShape).border(2.dp, if (sel) C.Accent else C.Faint, CircleShape), contentAlignment = Alignment.Center) {
                            if (sel) Box(Modifier.size(11.dp).clip(CircleShape).background(C.Fill))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(name, color = if (sel) C.Text else C.Dim, fontSize = 16.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                            Text(if (isXiaomiName(name)) "Gợi ý · band Xiaomi" else mac, color = if (isXiaomiName(name)) C.Green else C.Faint, fontSize = 12.sp)
                        }
                    }
                }
            }
            if (devices.isNotEmpty()) Text(
                "Không thấy band? Mở Mi Fitness để band kết nối với điện thoại rồi quay lại. Không cần gỡ Mi Fitness.",
                color = C.Dim, fontSize = 13.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 12.dp),
            )
        }
        Column(Modifier.padding(bottom = 20.dp)) {
            PrimaryButton("Tiếp", enabled = selected != null) {
                val mac = selected ?: return@PrimaryButton
                if (prefs.switchBand(mac)) linkState.value = LinkState.Idle
                prefs.bandName = devices.firstOrNull { it.second == mac }?.first ?: prefs.bandName
                wizardStep.value = 2
            }
            // Chưa có band vẫn tìm đường, dẫn đường và mô phỏng trên điện thoại được
            if (prefs.deviceMac.isBlank()) { Spacer(Modifier.height(10.dp)); SecondaryButton("Để sau") { wizardStep.value = 3 } }
        }
    }
}

/** Mở Mi Fitness. @return false nếu không mở được (khi đó hiện hướng dẫn mở tay). */
internal fun MainActivity.openMiFitness(): Boolean {
    val intent = listOf("com.xiaomi.wearable", "com.mi.health").firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
        ?: return false
    return try { startActivity(intent); true } catch (e: Exception) { false }
}

/** Hướng dẫn xuất log khi không tự mở được Mi Fitness. */
@Composable
internal fun MainActivity.MiFitnessGuideDialog(onDismiss: () -> Unit, onPickFile: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card,
        title = { Text("Mở Mi Fitness bằng tay", color = C.Text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("App không tự mở được Mi Fitness. Bạn làm theo các bước sau:", color = C.Dim, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                val steps = listOf(
                    "Tắt rồi bật lại Bluetooth, chờ band kết nối lại",
                    "Thoát ra màn hình chính, mở app Mi Fitness",
                    "Vào tab Hồ sơ → Giới thiệu ứng dụng này",
                    "Bấm vào logo Mi Fitness 10 lần cho tới khi hiện hộp thoại",
                    "Bấm OK, file log được lưu vào Download/wearablelog",
                    "Quay lại BandGo, bấm \"Chọn file log\"",
                )
                steps.forEachIndexed { i, t ->
                    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                        Box(Modifier.size(22.dp).clip(CircleShape).background(C.Fill), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(t, color = C.Text, fontSize = 14.sp)
                    }
                }
                Text(
                    "Nếu máy chưa cài Mi Fitness, cài từ Play Store rồi ghép band với app trước.",
                    color = C.Faint, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onPickFile) { Text("Chọn file log") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Đóng", color = C.Dim) } },
    )
}

@Composable
internal fun MainActivity.KeyStep() {
    var tick by remember { mutableIntStateOf(0) }
    tick
    var scanning by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var candidates by remember { mutableStateOf<List<KeyExtractor.Candidate>>(emptyList()) }
    var manual by remember { mutableStateOf(false) }
    var guide by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(OpenBandLog()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scanning = true; msg = "Đang đọc file log…"; candidates = emptyList()
        Thread {
            val result = try {
                contentResolver.openInputStream(uri)?.use { KeyExtractor.extract(it) } ?: throw IllegalStateException("Không mở được file")
            } catch (e: Exception) {
                runOnUiThread { scanning = false; msg = "Lỗi đọc file: ${e.message}" }
                return@Thread
            }
            runOnUiThread {
                scanning = false
                when {
                    result.isEmpty() -> msg = "Không thấy khóa trong file này. Tắt rồi bật Bluetooth, chờ band kết nối lại với Mi Fitness, rồi lấy file log lần nữa."
                    result.size == 1 -> {
                        prefs.authKey = result[0].key; msg = null; tick++
                        prefs.log("✓ Tìm thấy auth key trong log Mi Fitness (${result[0].deviceName ?: "?"})")
                    }
                    else -> { candidates = result; msg = "Có ${result.size} khóa, chọn khóa của band:" }
                }
            }
        }.start()
    }
    val ok = keyValid()
    val pager = androidx.compose.foundation.pager.rememberPagerState { KEY_STEPS.size }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            StepTitle("Lấy khóa của band", "Chỉ cần làm một lần. Vẫn dùng Mi Fitness bình thường.")
            if (ok) {
                Row(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Green.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Check, null, tint = C.Green, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Đã có khóa ••••" + prefs.authKey.takeLast(4), color = C.Green, fontSize = 15.sp)
                }
            }
            msg?.let { Text(it, color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp)) }
            if (candidates.isNotEmpty()) Card(Modifier.padding(top = 8.dp)) {
                candidates.forEachIndexed { i, c ->
                    if (i > 0) Divider()
                    Row(Modifier.fillMaxWidth().clickable {
                        prefs.authKey = c.key; candidates = emptyList(); msg = null; tick++
                        prefs.log("✓ Đã chọn auth key của ${c.deviceName ?: c.model ?: "?"}")
                    }.padding(16.dp)) {
                        Column {
                            Text(c.deviceName ?: c.model ?: "Thiết bị không rõ tên", color = C.Text, fontSize = 15.sp)
                            Text("••••" + c.key.takeLast(4) + " · gặp ${c.count} lần" + (c.lastSeen?.let { " · $it" } ?: ""), color = C.Dim, fontSize = 12.sp)
                        }
                    }
                }
            }
            if (!ok) {
                if (msg != null) Spacer(Modifier.height(14.dp))
                KeyGuide(pager)
            }
            Text(
                "Khóa chỉ lưu trong máy này. Đừng chia sẻ khóa ở nơi công khai.",
                color = C.Faint, fontSize = 12.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp),
            )
        }
        Column(Modifier.padding(bottom = 12.dp)) {
            if (ok) {
                PrimaryButton("Tiếp") { wizardStep.value = 3 }
                Spacer(Modifier.height(10.dp))
                SecondaryButton("Chọn file log khác") { picker.launch(arrayOf("*/*")) }
            } else {
                val pick = { if (!scanning) picker.launch(arrayOf("*/*")) }
                val pickText = if (scanning) "Đang đọc…" else "Chọn file log"
                // Nút chính đi theo bước đang xem
                when (pager.currentPage) {
                    0 -> PrimaryButton("Mở cài đặt Bluetooth") { openBluetoothSettings() }
                    KEY_STEPS.lastIndex -> PrimaryButton(pickText) { pick() }
                    else -> PrimaryButton("Mở Mi Fitness") { if (!openMiFitness()) guide = true }
                }
                Spacer(Modifier.height(10.dp))
                if (pager.currentPage == KEY_STEPS.lastIndex) SecondaryButton("Mở Mi Fitness") { if (!openMiFitness()) guide = true }
                else SecondaryButton(pickText) { pick() }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Text(
                    "Nhập khóa bằng tay", color = C.Dim, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { manual = true }.padding(12.dp),
                )
                if (!ok) Text(
                    "Để sau", color = C.Dim, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { wizardStep.value = 3 }.padding(12.dp),
                )
            }
        }
    }
    if (manual) KeyDialog(onDismiss = { manual = false }) { prefs.authKey = it; manual = false; tick++ }
    if (guide) MiFitnessGuideDialog(onDismiss = { guide = false }) { guide = false; picker.launch(arrayOf("*/*")) }
}

/** Bước 4: chọn Vietmap, Goong hoặc cả hai; không chọn gì thì dùng bản miễn phí. */
@Composable
internal fun MainActivity.ServiceStep() {
    val savedV = prefs.vietmapKey
    val savedG = prefs.goongKey
    var onV by remember { mutableStateOf(savedV.isNotBlank()) }
    var onG by remember { mutableStateOf(savedG.isNotBlank()) }
    var keyV by remember { mutableStateOf(savedV) }
    var keyG by remember { mutableStateOf(savedG) }
    var first by remember { mutableStateOf(if (prefs.motoProvider == MotoProvider.GOONG.id) MotoProvider.GOONG else MotoProvider.VIETMAP) }
    val both = onV && onG
    val none = !onV && !onG
    val hasSaved = savedV.isNotBlank() || savedG.isNotBlank()
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            StepTitle("Dịch vụ bản đồ", "Chọn một hoặc cả hai để tìm địa điểm và đường xe máy tốt hơn. Không bắt buộc.")
            ServiceCard(
                "Vietmap", "Đường dành riêng cho xe máy, có xét đường cấm theo giờ", onV, { onV = it }, keyV, { keyV = it },
                first = if (both) first == MotoProvider.VIETMAP else null, onFirst = { first = MotoProvider.VIETMAP },
                test = { Router.testVietmap(it) }, help = { openWeb("https://maps.vietmap.vn/") },
            )
            Spacer(Modifier.height(10.dp))
            ServiceCard(
                "Goong", "Nhiều quán, toà nhà, địa chỉ. Khoảng 300–500đ mỗi chuyến", onG, { onG = it }, keyG, { keyG = it },
                first = if (both) first == MotoProvider.GOONG else null, onFirst = { first = MotoProvider.GOONG },
                test = { Router.testGoong(it) }, help = { openGoongHelp() },
            )
            val notes = listOfNotNull(
                if (both) { if (first == MotoProvider.VIETMAP) "Dùng Vietmap trước. Chỉ đường bị lỗi thì tự chuyển sang Goong." else "Dùng Goong trước. Chỉ đường bị lỗi thì tự chuyển sang Vietmap." } else null,
                if ((savedV.isNotBlank() && !onV) || (savedG.isNotBlank() && !onG)) "Bỏ chọn sẽ xóa API Key đã lưu của dịch vụ đó." else null,
                "API Key chỉ lưu trong máy này. Đổi lại sau ở Cài đặt.",
            )
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (n in notes) Text(n, color = C.Dim, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        Column(Modifier.padding(top = 10.dp, bottom = 12.dp)) {
            PrimaryButton(if (none) "Dùng bản miễn phí" else "Hoàn tất", enabled = none || (onV && keyV.isNotBlank()) || (onG && keyG.isNotBlank())) {
                saveServices(if (onV) keyV else "", if (onG) keyG else "", if (both) first else null)
                finishSetup()
            }
            if (!none || hasSaved) Text(
                if (hasSaved) "Bỏ qua, giữ nguyên như cũ" else "Bỏ qua, dùng bản miễn phí", color = C.Dim, fontSize = 14.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clickable { finishSetup() }.padding(12.dp),
            ) else Spacer(Modifier.height(8.dp))
        }
    }
}

internal fun MainActivity.saveServices(vietmap: String, goong: String, first: MotoProvider?) {
    val changed = vietmap != prefs.vietmapKey || goong != prefs.goongKey || (first != null && first.id != prefs.motoProvider)
    if (!changed) return
    prefs.vietmapKey = vietmap
    prefs.goongKey = goong
    if (first != null) prefs.motoProvider = first.id
    val names = prefs.routeKeys.motoOrder().joinToString(", ") { it.label }
    prefs.log(if (names.isEmpty()) "Dịch vụ bản đồ: dùng bản miễn phí" else "Dịch vụ bản đồ: $names")
    prefsTick.intValue++
}

/** @param first null = chỉ chọn một dịch vụ, không cần ghi ưu tiên. */
@Composable
internal fun MainActivity.ServiceCard(
    name: String, sub: String, on: Boolean, onToggle: (Boolean) -> Unit, key: String, onKey: (String) -> Unit,
    first: Boolean?, onFirst: () -> Unit, test: (String) -> String?, help: () -> Unit,
) {
    var testing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var good by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(shape).background(C.Card).border(1.5.dp, if (on) C.Accent else C.Card, shape)) {
        Row(Modifier.fillMaxWidth().clickable { onToggle(!on) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(if (on) C.Fill else Color.Transparent).border(2.dp, if (on) C.Accent else C.Faint, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) { if (on) Icon(Icons.Rounded.Check, "Đã chọn", tint = Color.White, modifier = Modifier.size(16.dp)) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (first == true) Text(
                        "Ưu tiên", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(C.Fill).padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                    if (first == false) Text(
                        "Đặt ưu tiên", color = C.AccentText, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, C.Line, RoundedCornerShape(12.dp)).clickable(onClick = onFirst).padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                Text(sub, color = C.Dim, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (on) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp)) {
            KeyInput(key) { onKey(it); good = false; error = null }
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                val can = key.isNotBlank() && !testing
                if (good) Text("✓ API Key dùng được", color = C.Green, fontSize = 14.sp, modifier = Modifier.padding(vertical = 10.dp))
                else Text(
                    if (testing) "Đang kiểm tra…" else "Kiểm tra", color = if (can) C.AccentText else C.Dim, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable(enabled = can) {
                        testing = true; error = null
                        val k = key
                        Thread {
                            val e = test(k)
                            runOnUiThread { testing = false; if (keyNow[name] == k) { good = e == null; error = e } }
                        }.start()
                    }.padding(vertical = 10.dp),
                )
                Spacer(Modifier.weight(1f))
                Text("Cách lấy API Key", color = C.Dim, fontSize = 14.sp, modifier = Modifier.clickable(onClick = help).padding(vertical = 10.dp))
            }
            androidx.compose.runtime.SideEffect { keyNow[name] = key }
            error?.let { Text("✗ $it", color = C.Red, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(bottom = 8.dp)) }
        }
    }
}

internal fun MainActivity.finishSetup() {
    prefs.setupDone = true
    wizardStep.value = null
    // Mặt thử vẫn đang hiện trên band: trả lại mặt cũ cho gọn
    if (prefs.lastNavFaceId != null) restoreFace(quiet = true)
}
