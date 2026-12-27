package com.jun.bandnav

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.PlayArrow
import com.jun.bandnav.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jun.bandnav.ui.C

// Trang chính lúc đang dẫn đường.

internal fun MainActivity.maneuverBitmap(m: String, exitNo: Int?, px: Int, bg: Int, color: Int = android.graphics.Color.WHITE): Bitmap {
    val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    ManeuverIcon.draw(android.graphics.Canvas(b), m, px / 2f, px / 2f, px * 0.92f, color, exitNo, bg = bg)
    return b
}

/** Chưa có chỉ dẫn vì chưa có vị trí: nói rõ lý do, chờ lâu hoặc vị trí kém thì mời chạy mô phỏng. */
@Composable
private fun MainActivity.GpsWait() {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); tick++ } }
    tick
    val waiting = SelfNav.status.isBlank() || SelfNav.status == "Đang chờ GPS…"
    val weak = SelfNav.weak
    val late = android.os.SystemClock.elapsedRealtime() - SelfNav.waitSince > 10_000
    val sim = Sim.state != Sim.State.IDLE
    val title = if (!waiting) SelfNav.status else if (sim) "Đang chạy mô phỏng" else if (weak > 0) "Vị trí chưa chính xác" else if (late) "Chưa bắt được GPS" else "Đang chờ GPS…"
    val note = if (!waiting || sim) null
        else if (weak >= 1000) "Đang sai khoảng ${weak / 1000}km, nên ra chỗ thoáng"
        else if (weak > 0) "Đang sai khoảng ${(weak + 5) / 10 * 10}m, nên ra chỗ thoáng"
        else if (late) "Ra chỗ thoáng rồi chờ thêm một chút" else "Thường mất vài giây khi ở ngoài trời"
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 22.dp)) {
        Text(title, color = Color.White, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
        if (note != null) Text(note, color = C.OnBand, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 4.dp))
        if (waiting && !sim && (weak > 0 || late)) Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(23.dp)).background(Color.White).clickable { simFromWait() }.padding(start = 16.dp, end = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.Icon(Icons.Rounded.PlayArrow, null, tint = C.Band, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text("Chạy mô phỏng", color = C.Band, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Text("Xem trước, không cần đi thật", color = C.OnBand, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f))
        }
    }
}

/** Đang chờ GPS mà bấm Chạy mô phỏng: chạy tuyến đang dẫn, bấm Dừng là dừng cả chuyến. */
private fun MainActivity.simFromWait() {
    val t = TripStore.get(prefs) ?: return
    if (!prefs.enabled) Sim.sendToBand = false
    val err = Sim.start(this, t) { prefs.log(it) }
    if (err != null) { android.widget.Toast.makeText(this, err.tr(), android.widget.Toast.LENGTH_LONG).show(); return }
    SelfNav.withSim = true
    SelfNav.restart = true
    simOpen.value = true
}

/** Phần chỉ hướng tràn hết đầu màn hình, cùng màu với band: mũi tên, khoảng cách, tên đường, biển tốc độ và camera. */
@Composable
internal fun MainActivity.NavHeader() {
    val g = SelfNav.guidance
    val then = g?.thenManeuver
    Column(Modifier.fillMaxWidth().background(C.Bg).clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).background(C.Band)) {
        if (g == null) {
            GpsWait()
            return@Column
        }
        Row(Modifier.padding(start = 16.dp, end = 18.dp, top = 8.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            val icon = remember(g.maneuver, g.street) { maneuverBitmap(g.maneuver, Regex("""Lối ra (\d+)""").find(g.street.orEmpty())?.groupValues?.get(1)?.toIntOrNull(), 288, C.Band.toArgb()) }
            Image(icon.asImageBitmap(), NavFace.label(g.maneuver).tr(), Modifier.size(96.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                val d = g.distanceText.orEmpty()
                // Cỡ theo dp: chữ này đã rất to, không phóng thêm theo cỡ chữ của máy kẻo tràn
                val big = with(androidx.compose.ui.platform.LocalDensity.current) { (if (d.length <= 4) 54.dp else if (d.length == 5) 46.dp else 38.dp).toSp() }
                if (d.isNotBlank()) Text(d, color = Color.White, fontSize = big, lineHeight = big, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                val street = g.street
                val full = (if (street != null) "${NavFace.label(g.maneuver).lowercase().replaceFirstChar { c -> c.uppercase() }} vào $street" else g.instruction).tr()
                val lead = if (street != null && full.endsWith(street)) full.removeSuffix(street).trim() else ""
                if (lead.isNotEmpty()) Text(lead, color = C.OnBand, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
                Text(if (lead.isNotEmpty()) street.orEmpty() else full, color = Color.White, fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
            }
            val limit = if (prefs.showSpeed) RoadSigns.current?.limitAt(SelfNav.along) else null
            val cam = if (prefs.showCam) RoadSigns.current?.camAt(SelfNav.along) else null
            if (limit != null || cam != null) Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (limit != null) Image(remember(limit) { SignArt.speedBitmap(156, limit).asImageBitmap() }, "Giới hạn ${limit.kmh}km/h".tr(), Modifier.size(50.dp))
                if (cam != null) Image(remember { SignArt.cameraBitmap(144).asImageBitmap() }, "Camera phạt nguội".tr(), Modifier.size(46.dp))
            }
        }
        if (then != null) Row(Modifier.fillMaxWidth().background(C.BandDark).heightIn(min = 50.dp).padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val ti = remember(then) { maneuverBitmap(then, null, 84, C.BandDark.toArgb()) }
            Image(ti.asImageBitmap(), NavFace.label(then).tr(), Modifier.size(26.dp))
            Spacer(Modifier.width(14.dp))
            Text("Sau đó", color = C.OnBand, fontSize = 15.sp)
            Spacer(Modifier.width(8.dp))
            Text(g.thenStreet ?: (g.thenText ?: NavFace.label(then)).tr().replaceFirstChar { it.lowercase() }, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun MainActivity.ActiveNavSection(battery: String?, onBand: () -> Unit) {
    val g = SelfNav.guidance
    val t = TripStore.get(prefs)
    fun km(m: Double) = if (m < 1000) "${(m / 10).toInt() * 10}m" else "%.1fkm".format(java.util.Locale.ROOT, m / 1000).replace('.', ',')
    val done = t?.let { SelfNav.along.coerceIn(0.0, it.length) } ?: 0.0
    // Đang ở đường có camera phạt nguội: ghi tên đường, suốt đoạn đó
    val cam = if (prefs.showCam) RoadSigns.current?.camAt(SelfNav.along) else null
    if (cam != null) Row(Modifier.padding(bottom = 14.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Orange.copy(alpha = if (C.dark) 0.18f else 0.12f)).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (cam.junction) "Sắp tới camera phạt nguội" else "Đường có thể có camera phạt nguội", color = C.Orange, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
            Text(cam.name, color = C.Dim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        cam.left(SelfNav.along)?.let { Text(km(it), color = C.Orange, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = 12.dp)) }
    }

    // Giờ đến, quãng còn lại, tiến độ
    val eta = g?.eta.orEmpty()
    val time = Regex("""\d{1,2}:\d{2}""").find(eta)?.value
    val rest = eta.split("·").map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("Đến") }.joinToString(" · ")
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(time ?: "--:--", color = C.Green, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
            Text("đến nơi", color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp, bottom = 5.dp).weight(1f))
            if (rest.isNotBlank()) Text(rest, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
        }
        if (t != null) {
            Box(Modifier.padding(top = 10.dp, bottom = 8.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(C.Line)) {
                Box(Modifier.fillMaxWidth((done / t.length).toFloat().coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(C.Accent))
            }
            Row {
                Text("tới ${PlaceLabel.title(t.destName ?: "điểm đến")}", color = C.Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 10.dp))
                Text("Đã đi ${km(done)}", color = C.Dim, fontSize = 13.sp)
            }
            val lost = SelfNav.status.startsWith("Lệch") || SelfNav.status.startsWith("Không")
            if (lost) Text(SelfNav.status, color = C.Orange, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
        }
    }
    if (t != null) ThuThiem.bannedPass(t, System.currentTimeMillis(), SelfNav.along)?.let { TunnelWarning(it, Modifier.padding(top = 14.dp)) }

    // Chiếc band và các bước tiếp theo
    Row(Modifier.padding(top = 20.dp, start = 4.dp, end = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        val shot = BandShot.bitmap
        val state = linkState.value
        val off = !prefs.enabled && Sim.state == Sim.State.IDLE
        Column(Modifier.width(136.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BandDevice(shot, 122.dp, C.Card2, Modifier.height(236.dp), off || shot == null) { simOpen.value = true }
            Column(Modifier.padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onBand).padding(horizontal = 4.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val warn = prefs.deviceMac.isBlank() || state is LinkState.Error
                Text(
                    when {
                        prefs.deviceMac.isBlank() -> "Chưa chọn band"
                        state == LinkState.Running -> "Đang kết nối…"
                        state is LinkState.Error -> "Chưa kết nối"
                        off -> "Band đang tắt · Bật"
                        else -> shortBandName() + (battery?.let { " · $it%" } ?: "")
                    },
                    color = if (warn) C.Orange else C.Text, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                )
                if (!off && !warn) Text(if (shot != null) "cập nhật ${agoText(BandShot.at)} trước" else "Chưa gửi lên band", color = C.Dim, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center)
            }
        }
        // Các bước sau ngã rẽ hiện tại
        val turn = SelfNav.turnAlong ?: done
        val next = t?.steps.orEmpty().filter { it.along > turn + 1 && (it.along > 1.0 || it.maneuver == Maneuver.ARRIVE) }.take(3)
        if (t != null && next.isNotEmpty()) Column(Modifier.weight(1f)) {
            Text("Các bước tiếp theo", color = C.Dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 2.dp))
            for ((n, st) in next.withIndex()) {
                if (n > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(C.Line))
                Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    val ic = remember(st.maneuver, st.exitNo, C.dark) { maneuverBitmap(st.maneuver, st.exitNo, 72, C.Bg.toArgb(), C.Text.toArgb()) }
                    Image(ic.asImageBitmap(), NavFace.label(st.maneuver).tr(), Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        // Mũi tên đã nói hướng: có tên đường thì chỉ ghi tên đường
                        val text = if (st.maneuver == Maneuver.ARRIVE) PlaceLabel.title(t.destName ?: "Điểm đến") else t.streetOf(st) ?: t.instructionOf(st)
                        Text(text, color = C.Text, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(km(st.along - done), color = C.Dim, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }
    if (t != null) Text(
        "${if (t.vehicle == "car") "Ô tô" else "Xe máy"} · ${t.source}" + (if (t.fromOsm) "\n© OpenStreetMap contributors" else ""),
        color = C.Faint, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 4.dp, top = 12.dp),
    )
}

/** Bản đồ / Dừng khi đang dẫn đường: ghim ở đáy để lúc nào cũng bấm được. */
@Composable
internal fun MainActivity.NavButtons() {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GridButton("Bản đồ", Icons.Rounded.Map, C.Fill, Color.White, Modifier.weight(1f)) { simOpen.value = true }
        GridButton("Dừng", Icons.Rounded.Stop, C.FillRed, Color.White, Modifier.weight(1f)) { SelfNav.stop(this@NavButtons) }
    }
}
