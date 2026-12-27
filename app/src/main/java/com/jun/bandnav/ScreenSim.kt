package com.jun.bandnav

import android.content.Intent
import android.graphics.Bitmap
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.rounded.Image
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jun.bandnav.ui.C
import com.jun.bandnav.ui.Card

// Bản đồ hành trình và chạy mô phỏng.

/** Sang màn tìm điểm đến để chọn tuyến mô phỏng, chọn xong quay lại đây. */
internal fun MainActivity.chooseSimTrip() {
    pickForSim.value = true
    simOpen.value = false
    searchOpen.value = true
}

internal fun MainActivity.stopSim() {
    Sim.stop(this)
    prefs.log("Chạy thử: đã dừng")
    if (SelfNav.active && SelfNav.withSim) SelfNav.stop(this)
}

@Composable
internal fun MainActivity.SimScreen() {
    BackHandler { simOpen.value = false }
    // Mở từ lúc đang đi thật: chỉ là bản đồ, không bày nút mô phỏng dễ bấm nhầm
    var simPanel by remember { mutableStateOf(!SelfNav.active || Sim.state != Sim.State.IDLE) }
    var tick by remember { mutableIntStateOf(0) }
    var follow by remember { mutableStateOf(true) }
    var map by remember { mutableStateOf<Bitmap?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var needSetup by remember { mutableStateOf(false) }
    var speed by remember { mutableIntStateOf(Sim.speedKmh) }
    var toBand by remember {
        // Đã tắt "Hiện chỉ dẫn lên band" thì Chạy thử cũng không tự gửi, trừ khi bật công tắc ở màn này
        if (!prefs.enabled && Sim.state == Sim.State.IDLE) Sim.sendToBand = false
        mutableStateOf(Sim.sendToBand)
    }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); tick++ } }
    tick
    logTick.intValue
    val trip = if (Sim.state != Sim.State.IDLE) Sim.trip else TripStore.get(prefs) ?: Sim.trip   // vừa mô phỏng xong: giữ tuyến để xem lại, chạy lại
    val done = Sim.state == Sim.State.IDLE && trip != null && Sim.trip?.createdAt == trip.createdAt && Sim.along >= trip.length - 40
    val simUi = simPanel || !SelfNav.active
    // Vẽ lại bản đồ mỗi 2 giây (hoặc khi đổi chế độ xem)
    val nightMap = C.dark
    LaunchedEffect(tick / 2, follow, trip?.createdAt, nightMap) {
        val t = trip ?: run { map = null; return@LaunchedEffect }
        val a = if (Sim.trip?.createdAt == t.createdAt) Sim.along else if (SelfNav.active) SelfNav.along else 0.0
        map = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { SimMap.draw(t, a, follow, night = nightMap) }
    }
    Column(Modifier.fillMaxSize().background(C.Bg).verticalScroll(rememberScrollState())) {
        com.jun.bandnav.ui.BackTitle(if (simUi) "Chạy mô phỏng" else "Bản đồ") { simOpen.value = false }
        if (trip == null) {
            Text(
                "Chọn một điểm đến, app sẽ chạy giả lập dọc tuyến đường để bạn xem trước các chỗ rẽ. Không cần đi thật.",
                color = C.Dim, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 20.dp),
            )
            PrimaryButton("Chọn điểm đến") { chooseSimTrip() }
            return@Column
        }
        val a = if (Sim.trip?.createdAt == trip.createdAt) Sim.along else if (SelfNav.active) SelfNav.along else 0.0
        Text(
            "${PlaceLabel.title(trip.destName ?: "Điểm đến")} · ${"%.1f".format(a / 1000).replace('.', ',')} / ${"%.1f".format(trip.length / 1000).replace('.', ',')}km · ${trip.source}",
            color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp),
        )

        if (Sim.state == Sim.State.IDLE && !SelfNav.active) Text(
            "Đổi điểm đến", color = C.Accent, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 16.dp, bottom = 6.dp).clip(RoundedCornerShape(12.dp)).clickable { chooseSimTrip() }.padding(horizontal = 8.dp, vertical = 8.dp),
        )

        // Bản đồ đối chiếu
        Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Card)) {
            map?.let { Image(it.asImageBitmap(), "Bản đồ lộ trình".tr(), Modifier.fillMaxWidth().aspectRatio(SimMap.RATIO), contentScale = ContentScale.FillBounds) }
                ?: Box(Modifier.fillMaxWidth().aspectRatio(SimMap.RATIO), contentAlignment = Alignment.Center) { Text("Đang vẽ…", color = C.Dim) }
        }
        // Dưới bản đồ: 2 cột, trái là mặt đồng hồ, phải là phần điều khiển
        val shot = BandShot.bitmap
        val now = System.currentTimeMillis()
        val noMaps = !SelfNav.active && Sim.state != Sim.State.IDLE && NavStatus.lastGuidanceAt < Sim.startedAt && now - Sim.startedAt > 10_000
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val face = Modifier.fillMaxWidth().aspectRatio(NavFace.W.toFloat() / NavFace.H).clip(RoundedCornerShape(30.dp))
                if (shot != null) Image(shot.asImageBitmap(), "Màn hình đang hiện trên band".tr(), face, contentScale = ContentScale.FillBounds)
                else Box(face.background(C.Card).padding(14.dp), contentAlignment = Alignment.Center) {
                    Text(
                        when {
                            noMaps -> "Chưa nhận chỉ dẫn từ Google Maps"
                            BandShot.text.isNotBlank() -> BandShot.text
                            SelfNav.active -> SelfNav.status.ifBlank { "Đang tự dẫn đường…" }
                            Sim.state != Sim.State.IDLE && NavStatus.lastGuidanceAt >= Sim.startedAt -> "Đã nhận chỉ dẫn, đang gửi lên band…"
                            else -> "Màn hình band sẽ hiện ở đây"
                        },
                        color = C.Dim, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
                    )
                }
                // Luôn đúng 1 dòng để hàng nút bên dưới không bị đẩy lên xuống (nội dung chỉ dẫn đã có trên mặt đồng hồ)
                Text(
                    when {
                        shot != null -> "Cập nhật ${agoText(BandShot.at)} trước"
                        Sim.state == Sim.State.RUNNING && !noMaps -> "Đang vẽ…"
                        else -> "Chưa có ảnh"
                    },
                    color = C.Dim, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 8.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                val gap = Arrangement.spacedBy(8.dp)
                Row(horizontalArrangement = gap) {
                    SmallChip("Quanh mình", follow, Modifier.weight(1f)) { follow = true }
                    SmallChip("Toàn tuyến", !follow, Modifier.weight(1f)) { follow = false }
                }
                if (!simUi) {
                    Text("Đang dẫn đường theo vị trí thật của bạn.", color = C.Dim, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 14.dp))
                    Text(
                        "Chạy mô phỏng tuyến này", color = C.Accent, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(12.dp)).clickable { simPanel = true }.padding(vertical = 10.dp),
                    )
                    return@Column
                }
                Text("Tốc độ giả lập", color = C.Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                Column(verticalArrangement = gap) {
                    for (pair in listOf(20, 30, 40, 60, 80, 100).chunked(2)) Row(horizontalArrangement = gap) {
                        for (v in pair) SmallChip("${v}km/h", speed == v, Modifier.weight(1f)) { speed = v; Sim.speedKmh = v }
                    }
                }
                Row(Modifier.padding(top = 10.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Gửi lên band", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    AppSwitch(toBand, "Gửi lên band") { toBand = it; Sim.sendToBand = it }
                }
                Text(if (toBand) "Gửi và rung như đi thật" else "Chỉ xem trong app, band không rung", color = C.Dim, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
        // Hàng nút: luôn một chỗ, một chiều cao, đổi theo trạng thái
        if (simUi) Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val tint = if (C.dark) 0.16f else 0.10f
            if (Sim.state == Sim.State.RUNNING) GridButton("Tạm dừng", Icons.Rounded.Pause, C.Orange.copy(alpha = tint), C.Orange, Modifier.weight(1f)) { Sim.pause() }
            else GridButton(if (Sim.state == Sim.State.PAUSED) "Chạy tiếp" else if (done) "Chạy lại" else "Bắt đầu", Icons.Rounded.PlayArrow, C.Fill, Color.White, Modifier.weight(1f)) {
                val fresh = Sim.state == Sim.State.IDLE
                // Tới nơi thì lộ trình đã được xóa: đặt lại để chạy lại
                if (TripStore.get(prefs) == null) TripStore.set(prefs, trip)
                val err = Sim.start(this@SimScreen, trip) { prefs.log(it) }
                if (err != null) { msg = err; needSetup = true } else {
                    msg = null
                    // Đang dẫn đường sẵn: đi lại từ đầu tuyến và vẽ lại ảnh ngay
                    if (fresh && SelfNav.active) SelfNav.restart = true
                    // Lộ trình có bước rẽ: app tự dẫn đường theo vị trí giả lập, không cần Google Maps
                    if (trip.steps.isNotEmpty() && !SelfNav.active) SelfNav.start(this@SimScreen, withSim = true)
                }
            }
            if (Sim.state != Sim.State.IDLE) GridButton("Dừng", Icons.Rounded.Stop, C.Red.copy(alpha = tint), C.Red, Modifier.weight(1f)) { stopSim() }
        }
        msg?.let { Text(it, color = C.Orange, fontSize = 14.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp)) }
        if (shot == null && noMaps) Column(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(C.Orange.copy(alpha = 0.14f)).padding(16.dp),
        ) {
            Text(
                "Mở Google Maps, chọn ${trip.destName ?: "điểm đến"} rồi bấm Bắt đầu dẫn đường. Vị trí giả lập đang chạy, chỉ còn thiếu bước này.",
                color = C.Text, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 12.dp),
            )
            Text(
                "Mở Google Maps", color = C.OnOrange, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(C.Orange).clickable {
                    packageManager.getLaunchIntentForPackage("com.google.android.apps.maps")?.let { startActivity(it) }
                        ?: Toast.makeText(this@SimScreen, "Không mở được Google Maps".tr(), Toast.LENGTH_SHORT).show()
                }.padding(horizontal = 18.dp, vertical = 9.dp),
            )
        }
        if (simUi) Text(
            if (done) "Đã đến nơi, mô phỏng đã dừng."
            else if (trip.steps.isNotEmpty()) "App tự dẫn đường theo vị trí giả lập, không cần mở Google Maps."
            else "Lộ trình này lấy từ Google Maps: sau khi bấm Bắt đầu, mở Google Maps và dẫn đường tới ${trip.destName ?: "điểm đến"}.",
            color = C.Dim, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp),
        )
        Spacer(Modifier.height(28.dp))
    }
    if (needSetup) MockSetupDialog { needSetup = false }
}

/** Hướng dẫn chọn BandGo làm app vị trí mô phỏng. */
@Composable
internal fun MainActivity.MockSetupDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card,
        title = { Text("Bật vị trí mô phỏng", color = C.Text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val steps = listOf(
                    "Cài đặt → Thông tin điện thoại → bấm 7 lần vào \"Số bản dựng\" (hoặc \"Phiên bản MIUI/HyperOS\") để bật Tùy chọn nhà phát triển",
                    "Vào Tùy chọn nhà phát triển → \"Chọn ứng dụng vị trí mô phỏng\"",
                    "Chọn BandGo, quay lại đây bấm Bắt đầu",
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
                    "Thử xong, bấm Dừng. Khi đang mô phỏng, các app khác (Grab, ngân hàng…) cũng nhận vị trí giả.",
                    color = C.Faint, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                try { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) } catch (e: Exception) {
                    Toast.makeText(this, "Chưa bật Tùy chọn nhà phát triển".tr(), Toast.LENGTH_LONG).show()
                }
            }) { Text("Mở Tùy chọn nhà phát triển") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Đóng", color = C.Dim) } },
    )
}
