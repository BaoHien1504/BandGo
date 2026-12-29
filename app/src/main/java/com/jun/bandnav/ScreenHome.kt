package com.jun.bandnav

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.offset
import android.bluetooth.BluetoothManager
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Navigation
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
import androidx.compose.material.icons.rounded.Download
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jun.bandnav.ui.C
import com.jun.bandnav.ui.Card
import com.jun.bandnav.ui.Divider

// Trang chính, danh sách Gần đây, thẻ band và các hộp thoại về band.

internal class HomeCheck(val label: String, val ok: Boolean, val problem: String, val fixStep: Int?, val fix: (() -> Unit)? = null)

@Composable
internal fun MainActivity.HomeScreen() {
    resumeTick.intValue
    logTick.intValue
    var enabled by remember { mutableStateOf(prefs.enabled) }
    var showHelp by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    // Chỉ đếm giây khi đang dẫn đường; lúc rảnh chỉ vẽ lại khi trạng thái đổi
    LaunchedEffect(Unit) {
        var was = SelfNav.active to Sim.state
        while (true) {
            kotlinx.coroutines.delay(1000)
            val now = SelfNav.active to Sim.state
            if (now.first || now != was) tick++
            was = now
        }
    }
    tick
    val state = linkState.value
    val ready = prefs.deviceMac.isNotBlank() && keyValid()
    // Mỗi lần app nối vào band thì Mi Fitness bị ngắt, nên mở app không tự nối nữa: chỉ thử một lần sau khi cài đặt xong.
    // Bluetooth tắt thì biết ngay mà không cần nối.
    LaunchedEffect(ready, resumeTick.intValue) {
        if (!ready) return@LaunchedEffect
        val on = try { (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.isEnabled ?: false } catch (e: Exception) { true }
        val st = linkState.value
        if (!on) { if (st != LinkState.Running) linkState.value = LinkState.Error(BT_OFF) }
        else if (st is LinkState.Error && st.message == BT_OFF) linkState.value = LinkState.Idle
        else if (st == LinkState.Idle && prefs.lastBandInfo.isBlank()) runTest()
    }

    val checks = listOf(
        HomeCheck("Quyền", requiredPermsOk(), "Thiếu quyền vị trí hoặc Bluetooth", 0),
        HomeCheck("Band", prefs.deviceMac.isNotBlank() && state !is LinkState.Error, if (prefs.deviceMac.isBlank()) "Chưa chọn band" else "Band chưa kết nối được", if (prefs.deviceMac.isBlank()) 1 else null) { runTest() },
        HomeCheck("Khóa", keyValid(), "Chưa có khóa band", 2),
    )
    // Chưa chọn band thì khung band ở Trang chính đã mời chọn, không báo thêm lần nữa
    val problem = checks.firstOrNull { !it.ok }?.takeUnless { !SelfNav.active && prefs.deviceMac.isBlank() && it.label == "Band" }
    val last = prefs.lastBandInfo.split("|")
    val battery = (state as? LinkState.Ok)?.info?.battery?.toString() ?: last.getOrNull(2)?.ifBlank { null }
    val active = SelfNav.active
    androidx.compose.runtime.SideEffect { tealTop.value = active }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { tealTop.value = false } }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
    // Phần chỉ hướng đứng yên, cuộn bên dưới vẫn thấy
    if (active) NavHeader()
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        if (active) Spacer(Modifier.height(16.dp))
        else Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            AppLogo(34.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    append("Band")
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = C.Accent)); append("Go"); pop()
                },
                color = C.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            )
        }

        // Có vấn đề: hộp cảnh báo, phần tìm đường vẫn dùng được
        if (problem?.fix != null && problem.fixStep == null) {
            // Chỉ là band chưa kết nối: một hàng gọn, thẻ band bên dưới vẫn thấy được
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Orange.copy(alpha = 0.14f))
                    .clickable(onClickLabel = "Xem cách sửa".tr()) { showHelp = true }.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.WarningAmber, null, tint = C.Orange, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(problem.problem, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text("Chạm để xem cách sửa", color = C.Dim, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "Thử lại", color = C.OnOrange, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(C.Orange).clickable { problem.fix.invoke() }.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
        } else if (problem != null) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Orange.copy(alpha = 0.14f)).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WarningAmber, null, tint = C.Orange, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(problem.problem, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    if (problem.label == "Band") "Vẫn tìm đường được, nhưng chỉ dẫn chưa lên band. Kiểm tra Bluetooth và để band gần điện thoại."
                    else "Cần sửa để chỉ dẫn lên được band.",
                    color = C.Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp, bottom = 12.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (problem.fix != null) Text(
                        if (state == LinkState.Running) "Đang thử…" else "Thử lại", color = C.OnOrange, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(C.Orange).clickable { problem.fix.invoke() }.padding(horizontal = 18.dp, vertical = 10.dp),
                    )
                    Text(
                        if (problem.fixStep != null) "Sửa ngay" else "Xem cách sửa", color = if (problem.fix == null) C.OnOrange else C.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(RoundedCornerShape(20.dp))
                            .then(if (problem.fix == null) Modifier.background(C.Orange) else Modifier.border(1.dp, C.Orange.copy(alpha = 0.4f), RoundedCornerShape(20.dp)))
                            .clickable { wizardStep.value = problem.fixStep ?: 1 }.padding(horizontal = 18.dp, vertical = 10.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        if (!active && problem == null) SyncTip()
        if (active) ActiveNavSection(battery) {
            when {
                prefs.deviceMac.isBlank() -> wizardStep.value = 1
                state !is LinkState.Error && !enabled -> { enabled = true; prefs.enabled = true; tick++ }
                else -> runTest()
            }
        } else IdleSection(battery?.toIntOrNull(), enabled, onEnabled = { enabled = it; prefs.enabled = it }) { sheet.value = Sheet.PREVIEW }

        // Chừa chỗ để cuộn hết trang thì nút nổi không che thẻ band
        Spacer(Modifier.height(if (active) 20.dp else 84.dp))
    }
    if (active) NavButtons()
    }
    // Đang dẫn đường thì góc này là nút Dừng; đang có thông báo thì nhường chỗ cho thông báo
    androidx.compose.animation.AnimatedVisibility(
        visible = !active && faceMsg.value == null, modifier = Modifier.align(Alignment.BottomEnd),
        enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut(),
    ) { ThemeFab() }
    }
    if (showHelp) ConnectHelpDialog { showHelp = false }
}

/** Nút nổi ở góc phải dưới Trang chính: mở bảng Giao diện (sáng / tối). */
@Composable
internal fun MainActivity.ThemeFab() {
    Box(
        Modifier.padding(16.dp).shadow(8.dp, CircleShape).size(52.dp).clip(CircleShape).background(C.Card2).border(1.dp, C.Line, CircleShape)
            .clickable { sheet.value = Sheet.THEME },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Contrast, "Giao diện sáng tối", tint = C.AccentText, modifier = Modifier.size(24.dp)) }
}

/** Logo BandGo: hai lớp của icon app, cắt bo góc giống icon ngoài màn hình chính. */
@Composable
internal fun MainActivity.AppLogo(size: androidx.compose.ui.unit.Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.24f)), contentAlignment = Alignment.Center) {
        // Icon thích ứng rộng 108, phần nhìn thấy là 72 ở giữa → vẽ to 1,5 lần rồi cắt
        Image(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_bg), null, Modifier.requiredSize(size * 1.5f))
        Image(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_fg), "Logo BandGo", Modifier.requiredSize(size * 1.5f))
    }
}

/** "Xiaomi Smart Band 9 Pro CBA9" → "Band 9 Pro". */
internal fun MainActivity.shortBandName(): String {
    val n = prefs.bandName.trim()
    if (n.isBlank()) return "Band"
    return Regex("""(Band\s*\d+\s*(Pro|Active|NFC)?)""", RegexOption.IGNORE_CASE).find(n)?.value?.trim() ?: n.take(16)
}

@Composable
internal fun MainActivity.IdleSection(battery: Int?, enabled: Boolean, onEnabled: (Boolean) -> Unit, onPreview: () -> Unit) {
    resumeTick.intValue
    logTick.intValue
    var vehicle by remember { mutableStateOf(prefs.vehicle) }
    var here by remember { mutableStateOf<LatLon?>(null) }
    LaunchedEffect(Unit) {
        here = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { engine.bestLocation(1_800_000)?.let { LatLon(it.latitude, it.longitude) } }
    }
    // Ô tìm kiếm, nút đổi xe nằm bên trong
    Row(
        Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(30.dp)).background(if (C.dark) C.Card2 else C.Card)
            .clickable { searchOpen.value = true }.padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = C.Accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text("Bạn muốn đi đâu?", color = C.Dim, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        VehicleToggle(vehicle, Modifier.padding(start = 8.dp)) { vehicle = it; prefs.vehicle = it }
    }

    // Bản mới tự hiện bảng đúng một lần. Phần này chỉ có ở Trang chính lúc không dẫn đường, không tìm, không mô phỏng;
    // đang mở bảng khác thì thôi, lần sau về Trang chính mới hiện.
    val fresh = newVersion.value?.version
    LaunchedEffect(fresh, resumeTick.intValue) {
        if (fresh == null || prefs.updateShown == fresh) return@LaunchedEffect
        kotlinx.coroutines.delay(700)
        if (sheet.value != null || pendingShare.value != null || TurnEngine.navigating || SelfNav.active || Sim.state != Sim.State.IDLE) return@LaunchedEffect
        prefs.updateShown = fresh
        openUpdate(false)
    }
    // Có bản mới: một dòng gọn, bấm để xem có gì
    newVersion.value?.let { n ->
        Row(
            Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(18.dp)).background(C.Accent.copy(alpha = 0.14f))
                .clickable { openUpdate(true) }.padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Download, null, tint = C.Accent, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(12.dp))
            Text("Có bản ${n.version}", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("Xem", color = C.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp))
            IconButton(onClick = { prefs.updateHidden = n.version; newVersion.value = null }) { Icon(Icons.Rounded.Close, "Ẩn bản này", tint = C.Dim, modifier = Modifier.size(19.dp)) }
        }
    }

    // Chuyến trước còn lộ trình thì mời đi tiếp ngay trong khung band
    val trip = TripStore.get(prefs)?.takeIf { it.steps.isNotEmpty() }
    BandHero(battery, enabled, trip, onEnabled, onPreview)

    // Đã lưu / Gần đây, mỗi thẻ hiện tối đa 3 nơi
    prefsTick.intValue
    var savedOn by remember { mutableStateOf(savedTab()) }
    val saved = savedItems()
    // Nơi đang mời đi tiếp thì không lặp lại ở Gần đây
    val going = trip
    val recent = recentItems().filter { r -> going == null || !(r.place.name == going.destName || (r.place.pos != null && Geo.distance(r.place.pos, going.dest) < 30)) }
    // Luôn hiện, để máy mới cài cũng thấy chỗ nhập file
    run {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            PlaceTabs(savedOn, Modifier.weight(1f)) { savedOn = it }
            if ((if (savedOn) saved else recent).isNotEmpty()) Text("Xem tất cả", color = C.Accent, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { recentOpen.value = true }.padding(horizontal = 8.dp, vertical = 10.dp))
        }
        val shown = (if (savedOn) saved else recent).take(3)
        if (shown.isEmpty()) Text(
            if (savedOn) "Chưa lưu nơi nào. Mở một nơi rồi bấm Lưu." else "Chưa có nơi nào.",
            color = C.Dim, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
        )
        if (savedOn && saved.isEmpty()) SavedFileButtons(canExport = false)
        Column(Modifier.fillMaxWidth()) {
            for ((n, item) in shown.withIndex()) {
                val r = item.place
                if (n > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(C.Line))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable { pendingPick.value = r; searchOpen.value = true }.padding(horizontal = 4.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(item.icon, null, tint = if (item.saved != null) C.Accent else C.Dim, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        val near = here?.let { h -> r.pos?.let { Geo.distance(h, it) < 40_000 } } ?: false
                        val sub = item.sub(near)
                        Text(item.title, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (sub.isNotBlank()) Text(sub, color = C.Dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                    val h = here
                    if (h != null && r.pos != null) Text(distLabel(Geo.distance(h, r.pos)), color = C.Dim, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}

/** Hình chiếc band: thân máy với màn hình [bmp], dây chạy hết chiều cao khung. */
@Composable
internal fun BandDevice(bmp: Bitmap?, width: androidx.compose.ui.unit.Dp, strap: Color, modifier: Modifier = Modifier, dim: Boolean = false, onClick: () -> Unit) {
    val edge = width * 0.055f
    Box(modifier.width(width + edge * 2), contentAlignment = Alignment.Center) {
        Box(Modifier.width(width * 0.8f).fillMaxHeight().background(strap))
        val body = RoundedCornerShape(width * 0.25f)
        Box(Modifier.shadow(10.dp, body).clip(body).background(Color(0xFF0A0C0E)).border(1.5.dp, Color(0xFF59616B), body).clickable(onClickLabel = "Xem màn hình band".tr(), onClick = onClick).padding(edge)) {
            Box(Modifier.size(width, width * (NavFace.H.toFloat() / NavFace.W)).clip(RoundedCornerShape(width * 0.2f)).background(Color(0xFF14181C))) {
                bmp?.let { Image(it.asImageBitmap(), "Màn hình band".tr(), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, alpha = if (dim) 0.35f else 1f) }
            }
        }
    }
}

/** Khung band ở Trang chính: chiếc band, trạng thái, công tắc, hai việc hay dùng và chuyến đang dở. */
@Composable
internal fun MainActivity.BandHero(battery: Int?, enabled: Boolean, trip: TripRoute?, onEnabled: (Boolean) -> Unit, onPreview: () -> Unit) {
    resumeTick.intValue
    logTick.intValue
    prefsTick.intValue
    // Hiện ngay ảnh lần trước, khỏi nháy trống mỗi khi quay lại Trang chính
    var face by remember { mutableStateOf(sampleFace) }
    val dark = C.dark
    LaunchedEffect(dark, prefs.bandTheme, prefs.sendImage, prefs.hudStyle, I18n.english) { engine.previewScreen(null) { bmp, _ -> runOnUiThread { sampleFace = bmp; face = bmp } } }
    val state = linkState.value
    val none = prefs.deviceMac.isBlank()
    val off = none || !enabled || state is LinkState.Error
    val running = Sim.state != Sim.State.IDLE
    Column(Modifier.padding(top = 12.dp, bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(C.Band)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 208.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min).padding(start = 20.dp, end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            BandDevice(face, 112.dp, C.BandDark, Modifier.fillMaxHeight(), off, onPreview)
            if (none) Column(Modifier.weight(1f).padding(vertical = 14.dp)) {
                Text("Chưa có band", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Vẫn dẫn đường được trên điện thoại.", color = C.OnBand, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 5.dp, bottom = 14.dp))
                HeroButton("Chọn band", Modifier.fillMaxWidth()) { wizardStep.value = 1 }
                Text(
                    if (running) "Đang mô phỏng" else "Mô phỏng", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { simOpen.value = true }.padding(vertical = 11.dp),
                )
            } else Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { runTest() }.padding(vertical = 2.dp)) {
                        Text(shortBandName(), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            when {
                                state == LinkState.Running -> "Đang kết nối…"
                                state is LinkState.Error -> "Chưa kết nối"
                                !enabled -> "Đang tắt"
                                battery != null -> "Pin $battery%"
                                else -> "Sẵn sàng"
                            },
                            color = if (state is LinkState.Error) Color(0xFFFFC46B) else C.OnBand, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    androidx.compose.material3.Switch(
                        enabled, onEnabled, Modifier.padding(start = 6.dp).semantics { contentDescription = "Hiện chỉ dẫn lên band".tr() },
                        colors = androidx.compose.material3.SwitchDefaults.colors(
                            checkedThumbColor = C.BandDark, checkedTrackColor = C.BandSwitch, checkedBorderColor = C.BandSwitch,
                            uncheckedThumbColor = C.OnBand, uncheckedTrackColor = C.BandDark, uncheckedBorderColor = C.OnBand,
                        ),
                    )
                }
                HeroRow("Xem thử", Icons.Rounded.Visibility, onPreview)
                HeroRow(if (running) "Đang mô phỏng" else "Mô phỏng", Icons.Rounded.PlayArrow) { simOpen.value = true }
            }
        }
        if (!none) FaceChoice()
        // Chuyến đang dở: một dải ở đáy khung; không có chuyến thì khung tự thấp lại
        if (trip != null) Row(
            Modifier.fillMaxWidth().background(C.BandDark).heightIn(min = 68.dp).padding(start = 20.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(PlaceLabel.title(trip.destName ?: "Điểm đến"), color = Color.White, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val km = "%.1f".format(java.util.Locale.ROOT, trip.length / 1000).replace('.', ',')
                val min = if (trip.durationS > 0) " · " + SelfNavigator.durText(Math.max(1, Math.round(trip.durationS / 60).toInt())) else ""
                Text("${km}km$min", color = C.OnBand, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            }
            HeroButton("Đi tiếp", Modifier) { startSelfNav() }
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable {
                    TripStore.clear(prefs); prefs.log("Đã xóa lộ trình"); logTick.intValue++
                    noticeUndo("✓ Đã bỏ chuyến này") { TripStore.set(prefs, trip); logTick.intValue++ }
                },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, "Bỏ chuyến này", tint = Color.White, modifier = Modifier.size(20.dp)) }
        }
    }
}

/** Band hiện gì: bản đồ, hay một trong hai kiểu HUD. Dùng chung với "Ảnh bản đồ trên band" và "Kiểu HUD" trong Cài đặt. */
@Composable
private fun MainActivity.FaceChoice() {
    prefsTick.intValue   // hàm này không có tham số nào đổi, phải tự theo dõi thì nút đang chọn mới vẽ lại
    val now = if (prefs.sendImage) 0 else 1 + prefs.hudStyle.coerceIn(0, 1)
    Row(
        Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp).fillMaxWidth().clip(RoundedCornerShape(25.dp)).background(C.BandDark).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        listOf("Bản đồ", "Mũi tên", "Ngã rẽ").forEachIndexed { i, label ->
            val on = i == now
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(if (on) Color.White else Color.Transparent)
                    .selectable(on, role = Role.RadioButton) {
                        prefs.sendImage = i == 0
                        if (i > 0) prefs.hudStyle = i - 1
                        prefsTick.intValue++
                    }.padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = if (on) C.Band else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun HeroButton(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(23.dp)).background(Color.White).clickable(onClick = onClick).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
        Text(text, color = C.Band, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

/** Một việc trong khung band: icon, tên, mũi tên. */
@Composable
private fun HeroRow(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.16f)))
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = C.OnBand, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = Color.White, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = C.OnBand, modifier = Modifier.size(20.dp))
    }
}

/** Mở liên kết Google Maps đang có trong bộ nhớ tạm. */
internal fun MainActivity.pasteLink() {
    val clip = (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
    val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
    if (text.isNullOrBlank()) Toast.makeText(this, "Bộ nhớ tạm không có liên kết Google Maps".tr(), Toast.LENGTH_SHORT).show()
    else { pendingShare.value = text; searchOpen.value = true }
}

/** Tất cả nơi đã lưu hoặc gần đây: tìm trong danh sách, chạm để xem đường, X để bỏ. */
@Composable
internal fun MainActivity.RecentScreen() {
    BackHandler(enabled = sheet.value == null) { recentOpen.value = false }
    var query by remember { mutableStateOf("") }
    var savedOn by remember { mutableStateOf(savedTab()) }
    var all by remember { mutableStateOf(if (savedOn) savedItems() else recentItems()) }
    fun reload() { all = if (savedOn) savedItems() else recentItems() }
    // Vừa nhập file hoặc hoàn tác: đọc lại
    LaunchedEffect(prefsTick.intValue) { reload() }
    var here by remember { mutableStateOf<LatLon?>(null) }
    LaunchedEffect(Unit) {
        here = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { engine.bestLocation(1_800_000)?.let { LatLon(it.latitude, it.longitude) } }
    }
    val list = remember(all, query) {
        val q = fold(query)
        if (q.isBlank()) all else all.filter { fold(it.title + " " + it.place.name + " " + it.place.address).contains(q) }
    }
    Column(Modifier.fillMaxSize()) {
        com.jun.bandnav.ui.BackTitle(if (savedOn) "Đã lưu" else "Gần đây") { recentOpen.value = false }
        PlaceTabs(savedOn, Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp)) { savedOn = it; query = ""; reload() }
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp)).background(C.Card2).padding(start = 18.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = C.Accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text(if (savedOn) "Tìm nơi đã lưu" else "Tìm nơi đã đi", color = C.Dim, fontSize = 15.sp)
                androidx.compose.foundation.text.BasicTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = C.Text, fontSize = 15.sp),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(C.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Xóa chữ", tint = C.Dim, modifier = Modifier.size(18.dp)) }
        }
        if (list.isEmpty()) Text(
            if (all.isEmpty() && savedOn) "Chưa lưu nơi nào. Mở một nơi rồi bấm Lưu." else if (all.isEmpty()) "Chưa có nơi nào." else "Không có nơi nào khớp.",
            color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            items(list.size) { i ->
                val item = list[i]
                val p = item.place
                val top = if (i == 0) 20.dp else 0.dp
                val bottom = if (i == list.lastIndex) 20.dp else 0.dp
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom)).background(C.Card)) {
                    if (i > 0) Divider()
                    Row(
                        Modifier.fillMaxWidth().clickable { pendingPick.value = p; searchOpen.value = true }.padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(36.dp).clip(CircleShape).background(C.Card2), contentAlignment = Alignment.Center) {
                            Icon(item.icon, null, tint = if (item.saved != null) C.Accent else C.Dim, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            val sub = item.sub(false)
                            Text(item.title, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (sub.isNotBlank()) Text(sub, color = C.Dim, fontSize = 12.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                        }
                        val h = here
                        if (h != null && p.pos != null) {
                            val d = Geo.distance(h, p.pos)
                            Text(
                                distLabel(d),
                                color = C.Dim, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                        IconButton(onClick = {
                            val s = item.saved
                            if (s != null) {
                                val before = prefs.savedPlaces
                                prefs.savedPlaces = Saved.write(Saved.read(before).filter { it != s }); reload()
                                noticeUndo("✓ Đã bỏ ${s.name}") { prefs.savedPlaces = before; reload() }
                            } else {
                                val before = prefs.recentPlaces
                                Places.forget(prefs, p); reload()
                                noticeUndo("✓ Đã bỏ ${PlaceLabel.title(p.name)}") { Places.restore(prefs, before); reload() }
                            }
                        }) { Icon(Icons.Rounded.Close, "Bỏ ${item.title}", tint = C.Dim, modifier = Modifier.size(18.dp)) }
                    }
                }
            }
            if (savedOn && query.isBlank()) item { SavedFileButtons(all.isNotEmpty(), Modifier.padding(top = 16.dp)) }
        }
    }
}

/** Band không kết nối được: lỗi vừa gặp và các việc nên thử. */
@Composable
internal fun MainActivity.ConnectHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card,
        title = { Text("Band chưa kết nối được", color = C.Text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                (linkState.value as? LinkState.Error)?.message?.let { Text(it, color = C.Dim, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(bottom = 10.dp)) }
                listOf(
                    "Để band gần điện thoại, tắt rồi bật lại Bluetooth",
                    "Mở Mi Fitness, chờ band kết nối lại rồi quay về đây bấm Thử lại",
                    "Nếu vừa ghép lại band hoặc đổi band: vào Cài đặt → Band để chọn lại band và lấy khóa mới",
                ).forEachIndexed { i, t ->
                    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                        Box(Modifier.size(22.dp).clip(CircleShape).background(C.Fill), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(t, color = C.Text, fontSize = 14.sp, lineHeight = 20.sp)
                    }
                }
                Text("Vẫn tìm đường và dẫn đường trên điện thoại được khi band chưa kết nối.", color = C.Dim, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onDismiss(); runTest() }) { Text("Thử lại") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Đóng", color = C.Dim) } },
    )
}

/** Bảng xem thử màn hình band. Chiều cao không đổi trong lúc dựng ảnh / gửi thử để bảng không nhảy. */
@Composable
internal fun MainActivity.PreviewSheet() {
    // Mở ra là có ảnh ngay (ảnh đang nằm trên thẻ band), dựng xong ảnh mới thì thay vào
    var preview by remember { mutableStateOf(sampleFace) }
    var info by remember { mutableStateOf("${NavFace.label(Maneuver.RIGHT)} (khu phố mẫu)") }
    var iconIdx by remember { mutableIntStateOf(-1) }
    var kind by remember { mutableIntStateOf(0) }
    fun show(m: String?, text: String? = null) {
        val want = kind
        engine.previewScreen(m) { bmp, i ->
            runOnUiThread { if (kind == want) { if (bmp != null && preview?.sameAs(bmp) != true) preview = bmp; info = text ?: i } }
        }
    }
    LaunchedEffect(Unit) {
        // Chờ bảng trượt lên xong rồi mới dựng lại, khỏi tranh việc với hiệu ứng
        kotlinx.coroutines.delay(if (preview == null) 0 else 350)
        if (kind == 0) show(null)
    }
    Text("Xem thử màn hình", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Column(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BandScreenPreview(preview)
        // Kết quả gửi thử hiện ngay ở dòng này; luôn chừa đủ hai dòng
        val msg = faceMsg.value
        Box(Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 40.dp), contentAlignment = Alignment.Center) {
            Text(
                msg ?: info, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                color = if (msg == null) C.Dim else if (msg.startsWith("✗")) C.Red else if (msg.startsWith("✓")) C.Green else C.Text,
            )
        }
        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Còn 300m", kind == 0, Modifier.weight(1f)) { kind = 0; show(null) }
                Chip("Còn xa", kind == 1, Modifier.weight(1f)) { kind = 1; show("far") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Đến nơi", kind == 2, Modifier.weight(1f)) { kind = 2; show("arrive") }
                Chip("Các mũi tên", kind == 3, Modifier.weight(1f)) {
                    kind = 3
                    // Tắt ảnh bản đồ thì xem được cả ngã 5, 6, 7 của HUD
                    val all = if (prefs.sendImage) PREVIEW_MANEUVERS else PREVIEW_MANEUVERS.take(2) + TurnEngine.WAYS.keys + PREVIEW_MANEUVERS.drop(2)
                    iconIdx = (iconIdx + 1) % all.size
                    val m = all[iconIdx]
                    val name = TurnEngine.WAYS[m]?.let { "NGÃ ${it.third.ways}" } ?: NavFace.label(m)
                    show(m, "${iconIdx + 1}/${all.size} · $name · chạm lại để xem tiếp")
                }
            }
        }
        Row(Modifier.padding(top = 16.dp)) {
            SheetButton(if (faceBusy.value) "Đang gửi…" else "Gửi thử lên band", C.Fill, !faceBusy.value && prefs.deviceMac.isNotBlank(), Modifier.weight(1f)) { sendTestFace() }
        }
    }
}

/** Khung giống màn hình band 336×480. */
@Composable
internal fun MainActivity.BandScreenPreview(bmp: Bitmap?) {
    Box(
        Modifier.width(168.dp).height(240.dp).clip(RoundedCornerShape(34.dp)).background(C.Card2),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) {
            // Ảnh cũ nằm yên bên dưới, ảnh mới hiện dần đè lên: không lúc nào lộ nền nên không nháy
            var base by remember { mutableStateOf(bmp) }
            if (base !== bmp) Image(remember(base) { base.asImageBitmap() }, null, Modifier.fillMaxSize())
            androidx.compose.runtime.key(bmp) {
                val alpha = remember { androidx.compose.animation.core.Animatable(if (base === bmp) 1f else 0f) }
                LaunchedEffect(Unit) { alpha.animateTo(1f, androidx.compose.animation.core.tween(160)); base = bmp }
                Image(remember { bmp.asImageBitmap() }, null, Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value })
            }
        } else {
            Text("Đang dựng…", color = C.Dim, fontSize = 13.sp)
        }
    }
}

/** Chọn xe máy / ô tô: hai hình cạnh nhau, ô màu trượt sang bên đang chọn. */
@Composable
internal fun VehicleToggle(vehicle: String, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    val x by androidx.compose.animation.core.animateDpAsState(if (vehicle == "car") 44.dp else 0.dp, androidx.compose.animation.core.tween(180), label = "vehicle")
    Box(modifier.size(96.dp, 44.dp).clip(RoundedCornerShape(22.dp)).background(if (C.dark) C.Bg else C.Line).padding(4.dp)) {
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(x.roundToPx(), 0) }.size(44.dp, 36.dp).clip(RoundedCornerShape(18.dp)).background(C.Fill))
        Row(Modifier.selectableGroup()) {
            for ((id, icon, name) in listOf(Triple("bike", Icons.Rounded.TwoWheeler, "Xe máy"), Triple("car", Icons.Rounded.DirectionsCar, "Ô tô"))) {
                val on = vehicle == id
                Box(
                    Modifier.size(44.dp, 36.dp).clip(RoundedCornerShape(18.dp))
                        .selectable(on, role = androidx.compose.ui.semantics.Role.RadioButton) { if (!on) onPick(id) },
                    contentAlignment = Alignment.Center,
                ) { Icon(icon, name.tr(), tint = if (on) Color.White else C.Dim, modifier = Modifier.size(20.dp)) }
            }
        }
    }
}
