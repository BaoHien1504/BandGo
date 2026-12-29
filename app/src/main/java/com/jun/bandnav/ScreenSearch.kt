package com.jun.bandnav

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.PlayArrow
import com.jun.bandnav.ui.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import com.jun.bandnav.ui.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jun.bandnav.ui.C
import com.jun.bandnav.ui.Card
import com.jun.bandnav.ui.SectionLabel

// Tìm điểm đến và xem trước lộ trình.

@Composable
internal fun MainActivity.DestinationScreen() {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    // Chạm một nơi "Gần đây" ở Trang chính: vào thẳng màn xem đường, Quay lại thì về đúng chỗ cũ
    var picked by remember { mutableStateOf(pendingPick.value) }
    var direct by remember { mutableStateOf(pendingPick.value != null) }
    var retry by remember { mutableIntStateOf(0) }
    var usedRetry by remember { mutableIntStateOf(0) }
    /** Giờ đã tìm tuyến đang hiện, null = vừa tìm xong. */
    var foundAt by remember { mutableStateOf<Long?>(null) }
    val forSim = pickForSim.value
    fun back() {
        if (picked != null && !direct) { picked = null; return }
        searchOpen.value = false
        // Đang chọn tuyến để mô phỏng: quay về màn mô phỏng
        if (pickForSim.value) { pickForSim.value = false; simOpen.value = true }
    }
    /** Lưu tuyến đang chọn rồi mở màn mô phỏng. */
    fun simulate(t: TripRoute) {
        TripStore.set(prefs, t)
        prefs.log("Chọn tuyến để mô phỏng: ${TripStore.describe(t)}")
        Thread { TripStore.prefetchMap(prefs, t) }.start()
        picked = null; searchOpen.value = false; pickForSim.value = false; simOpen.value = true
    }
    var routes by remember { mutableStateOf<List<Pair<TripRoute, String?>>>(emptyList()) }
    var sel by remember { mutableIntStateOf(0) }
    val route = routes.getOrNull(sel)?.first
    var routing by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var vehicle by remember { mutableStateOf(prefs.vehicle) }
    var map by remember { mutableStateOf<Bitmap?>(null) }
    var recent by remember { mutableStateOf(Places.recent(prefs).take(8)) }
    var here by remember { mutableStateOf<LatLon?>(null) }
    /** Tỉnh / thành phố đang đứng: chỉ tìm trong đó. */
    var city by remember { mutableStateOf<String?>(null) }
    /** Tìm theo điểm chia sẻ: không giới hạn thành phố. */
    var noCity by remember { mutableStateOf(false) }
    var shareMsg by remember { mutableStateOf<String?>(null) }
    /** Điểm lấy từ liên kết Google Maps (có tọa độ). */
    var googlePlace by remember { mutableStateOf<Place?>(null) }
    /** Kết quả cùng tên của dịch vụ đang chọn quanh điểm Google. */
    var samePlaces by remember { mutableStateOf<List<Place>>(emptyList()) }
    var via by remember { mutableStateOf<List<LatLon>>(emptyList()) }
    /** Nơi đang xem và chính nơi đó khi đã tra ra tọa độ (để lưu). */
    var fixed by remember { mutableStateOf<Pair<Place, Place>?>(null) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    BackHandler(enabled = sheet.value == null) { back() }
    LaunchedEffect(Unit) {
        here = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { engine.bestLocation(1_800_000)?.let { LatLon(it.latitude, it.longitude) } }
    }
    LaunchedEffect(here) {
        val h = here ?: return@LaunchedEffect
        city = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            Places.currentProvince(applicationContext, h, prefs.routeKeys) { prefs.log(it) }
        }
    }
    var offline by remember { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) }
    // Chỉ hỏi OpenStreetMap cho đúng câu người dùng đã bấm nút tìm
    var osmFor by remember { mutableStateOf("") }
    LaunchedEffect(query, city, noCity, again) {
        offline = false
        if (query.trim().length < 2) { results = emptyList(); searched = false; return@LaunchedEffect }
        kotlinx.coroutines.delay(450)
        searching = true
        val prov = if (noCity) null else city
        results = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try { Places.search(applicationContext, query, here, prefs.routeKeys, prov, osmFor == query) { prefs.log(it) } } catch (e: java.io.IOException) { offline = true; emptyList() }
        }
        searching = false; searched = true
    }
    LaunchedEffect(pendingPick.value) {
        val p = pendingPick.value ?: return@LaunchedEffect
        googlePlace = null; samePlaces = emptyList(); via = emptyList()
        picked = p; direct = true
        pendingPick.value = null
    }
    // Nhận địa điểm / chỉ đường chia sẻ từ Google Maps
    LaunchedEffect(pendingShare.value) {
        val text = pendingShare.value ?: return@LaunchedEffect
        // Không xóa pendingShare ở đây: đổi khóa sẽ hủy chính việc đang chạy. Xóa khi xong (finally).
        picked = null; direct = false; googlePlace = null; samePlaces = emptyList(); via = emptyList()
        shareMsg = "Đang đọc liên kết Google Maps…"
        try {
            val target = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                ShareLink.findUrl(text)?.let { url ->
                    try { ShareLink.parse(ShareLink.resolve(url)) } catch (e: Exception) { prefs.log("Không mở được liên kết: ${e.message}"); null }
                        ?: ShareLink.parse(url)
                }
            }
            // Chia sẻ địa điểm thường có dạng "Tên\nĐịa chỉ\nliên kết"
            val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() && !it.contains("http") }
            val dest = target?.dest
            val full = dest?.name?.trim()?.takeIf { it.isNotBlank() } ?: lines.joinToString(", ")
            val name = (dest?.name?.substringBefore(",")?.trim()?.takeIf { it.isNotBlank() } ?: lines.firstOrNull() ?: "").trim()
            if (target?.mode != null) { vehicle = target.vehicle; prefs.vehicle = target.vehicle }
            via = target?.via.orEmpty()
            val pos = dest?.pos
            prefs.log("Nhận từ Google Maps: ${name.ifBlank { "?" }}" + (pos?.let { " (có tọa độ)" } ?: " (không có tọa độ, tìm bằng ${prefs.routeKeys.current?.label ?: "Native"})"))
            if (pos != null) {
                val gp = Place(name.ifBlank { "Điểm từ Google Maps" }, full, pos)
                googlePlace = gp
                picked = gp
                shareMsg = null
                if (name.length >= 2) {
                    samePlaces = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        try { Places.searchNear(applicationContext, name, pos, prefs.routeKeys) { prefs.log(it) } } catch (e: Exception) { emptyList() }
                    }.take(4)
                }
            } else if (name.length >= 2) {
                noCity = true
                query = name
                shareMsg = "Tìm \"$name\" từ Google Maps (không giới hạn thành phố)"
            } else {
                shareMsg = "Không đọc được địa điểm trong nội dung chia sẻ"
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            shareMsg = "Không đọc được liên kết: ${e.message}"
            prefs.log("Không đọc được liên kết chia sẻ: ${e.message}")
        } finally {
            if (pendingShare.value == text) pendingShare.value = null
        }
    }
    // Nhập key hoặc đổi dịch vụ ngay ở màn này thì tìm lại đường
    prefsTick.intValue
    val routeKeys = prefs.routeKeys
    LaunchedEffect(picked, vehicle, via, routeKeys, retry) {
        val p = picked ?: return@LaunchedEffect
        routing = true; err = null; routes = emptyList(); sel = 0; map = null
        try {
            val list = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val keys = prefs.routeKeys
                val pp = RouteCache.resolve(p) { Places.resolve(it, keys) }
                if (pp.pos != null) fixed = p to pp
                val from = engine.freshLocation()?.let { LatLon(it.latitude, it.longitude) }
                    ?: throw IllegalStateException(if (!has(android.Manifest.permission.ACCESS_FINE_LOCATION)) NO_PERM else NO_GPS)
                if (!Saved.isLabel(Saved.read(prefs.savedPlaces), pp)) Places.remember(prefs, pp)
                val dest = pp.pos!!
                // Bấm "Tìm lại" / "Thử lại" thì luôn hỏi dịch vụ
                val old = if (retry == usedRetry) RouteCache.get(from, dest, via, vehicle, keys) else null
                usedRetry = retry
                foundAt = old?.at
                if (old != null) prefs.log("Dùng lại tuyến vừa tìm, không gọi ${old.routes.first().source}")
                (old?.routes ?: Router.routes(from, dest, via, vehicle, keys, alternatives = true) { prefs.log(it) }
                    .also { RouteCache.put(from, dest, via, vehicle, keys, it) })
                    .map { r -> TripRoute.of(r, dest, pp.name, via, vehicle) to r.via() }
            }
            routes = list
            list.forEachIndexed { i, (r, _) ->
                ThuThiem.bannedPass(r, System.currentTimeMillis())?.let {
                    prefs.log("Cảnh báo: tuyến ${i + 1}/${list.size} của ${r.source} qua hầm Thủ Thiêm khoảng $it, giờ cấm xe máy 23h–4h")
                }
            }
            if (list.size > 1) prefs.log("Có ${list.size} tuyến để chọn (${list.first().first.source})")
            routing = false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            err = e.message ?: "Lỗi không rõ"
            prefs.log("Tìm đường lỗi: ${e.message}")
        }
        routing = false
    }

    // Vẽ lại bản đồ khi đổi tuyến
    val nightMap = C.dark
    LaunchedEffect(routes, sel, nightMap) {
        val t = routes.getOrNull(sel)?.first ?: return@LaunchedEffect
        val others = routes.filterIndexed { i, _ -> i != sel }.map { it.first.points }
        map = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { SimMap.draw(t, 0.0, false, others = others, night = nightMap) }
    }

    Column(Modifier.fillMaxSize().background(C.Bg)) {
        // Lưu được khi đã có tọa độ
        val spot = picked?.let { p -> fixed?.takeIf { it.first === p }?.second ?: p.takeIf { it.pos != null } }
        com.jun.bandnav.ui.BackTitle(if (picked == null) "Tìm điểm đến" else "Xem trước lộ trình", end = spot?.let { s -> { SaveButton(s) } }) { back() }
        val p = picked
        if (p == null) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; shareMsg = null },
                singleLine = true,
                placeholder = { Text("Tên địa điểm, địa chỉ…", color = C.Faint) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = C.Dim) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Xóa", tint = C.Dim) } },
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, color = C.Text),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.Accent, unfocusedBorderColor = C.Line),
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().focusRequester(focus),
            )
            LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: Exception) {} }
            val hint = shareMsg ?: city?.let { if (noCity) null else "Chỉ tìm trong $it" }
            if (hint != null || noCity) Row(Modifier.padding(start = 24.dp, end = 16.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(hint ?: "Tìm mọi nơi", color = C.Dim, fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (city != null) Text(
                    if (noCity) "Chỉ $city" else "Tìm mọi nơi", color = C.Accent, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { noCity = !noCity; shareMsg = null }.padding(8.dp),
                )
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (query.trim().length < 2) {
                    Row(
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Card)
                            .clickable { pasteLink() }.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.ContentPaste, null, tint = C.Accent, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(14.dp))
                        Text("Dán liên kết Google Maps", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                    val saved = savedItems()
                    if (saved.isNotEmpty()) {
                        SectionLabel("Đã lưu")
                        Card { for (s in saved.take(5)) SavedRow(s, here) { picked = s.place } }
                    }
                    if (recent.isNotEmpty()) {
                        SectionLabel("Gần đây")
                        Card {
                            for (r in recent) PlaceRow(r, Icons.Rounded.History, here = here, onRemove = {
                                val before = prefs.recentPlaces
                                Places.forget(prefs, r); recent = Places.recent(prefs).take(8)
                                noticeUndo("✓ Đã bỏ ${PlaceLabel.title(r.name)}") { Places.restore(prefs, before); recent = Places.recent(prefs).take(8) }
                            }) { picked = r }
                        }
                    } else if (saved.isEmpty()) {
                        Text(
                            "Gõ tên địa điểm hoặc địa chỉ. " + (prefs.routeKeys.current?.let { "Tìm bằng ${it.label}." } ?: "Chưa có API Key Vietmap hay Goong nên tìm bằng dịch vụ Native / OpenStreetMap (ít địa điểm hơn)."),
                            color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(24.dp),
                        )
                    }
                } else {
                    // Gõ trúng tên nơi đã lưu thì hiện ngay, khỏi chờ dịch vụ
                    val q = fold(query)
                    val hits = savedItems().filter { fold(it.title + " " + it.place.address).contains(q) }.take(3)
                    if (hits.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Card { for (s in hits) SavedRow(s, here) { picked = s.place } }
                    }
                    if (searching) Text("Đang tìm…", color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(24.dp))
                    else if (searched && offline) Column(Modifier.padding(24.dp)) {
                        Text("Không tìm được: không có mạng, hoặc dịch vụ đang bận.", color = C.Text, fontSize = 14.sp, lineHeight = 20.sp)
                        Text(
                            "Thử lại", color = C.OnOrange, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 12.dp).clip(RoundedCornerShape(20.dp)).background(C.Orange).clickable { osmFor = query; again++ }.padding(horizontal = 18.dp, vertical = 10.dp),
                        )
                    }
                    else if (searched && results.isEmpty()) Column(Modifier.padding(24.dp)) {
                        Text(if (!noCity && city != null) "Không tìm thấy trong $city. Bấm \"Tìm mọi nơi\" ở trên nếu điểm đến ở tỉnh khác." else "Không tìm thấy. Thử ghi rõ hơn (thêm phường, thành phố).",
                            color = C.Dim, fontSize = 14.sp, lineHeight = 20.sp)
                        if (osmFor != query) Text(
                            "Tìm trên OpenStreetMap", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 12.dp).clip(RoundedCornerShape(20.dp)).background(C.Fill).clickable { osmFor = query; again++ }.padding(horizontal = 18.dp, vertical = 10.dp),
                        )
                    }
                    if (results.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Card { for (r in results) PlaceRow(r, Icons.Rounded.Place, here = here) { picked = r } }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text(p.name, color = C.Text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 24.dp))
                if (p.address.isNotBlank() && p.address != p.name) Text(p.address, color = C.Dim, fontSize = 13.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp))
                Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { Chip("Xe máy", vehicle == "bike", Modifier.fillMaxWidth()) { vehicle = "bike"; prefs.vehicle = "bike" } }
                    Box(Modifier.weight(1f)) { Chip("Ô tô", vehicle == "car", Modifier.fillMaxWidth()) { vehicle = "car"; prefs.vehicle = "car" } }
                }
                Spacer(Modifier.height(12.dp))
                Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Card)) {
                    map?.let { Image(it.asImageBitmap(), "Bản đồ lộ trình".tr(), Modifier.fillMaxWidth().aspectRatio(SimMap.RATIO), contentScale = ContentScale.FillBounds) }
                        ?: Box(Modifier.fillMaxWidth().aspectRatio(SimMap.RATIO), contentAlignment = Alignment.Center) {
                            val e = err
                            if (e != null && !routing) Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Rounded.WarningAmber, null, tint = C.Orange, modifier = Modifier.size(26.dp))
                                Text(e, color = C.Text, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 14.dp))
                                if (e == NO_GPS) Text(
                                    "Bật Vị trí", color = C.AccentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(bottom = 6.dp).clip(RoundedCornerShape(20.dp)).clickable {
                                        try { startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } catch (_: Exception) {}
                                    }.padding(horizontal = 18.dp, vertical = 10.dp),
                                )
                                Text(
                                    if (e == NO_PERM) "Mở cài đặt quyền" else "Thử lại", color = C.OnOrange, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(C.Orange).clickable { if (e == NO_PERM && !has(android.Manifest.permission.ACCESS_FINE_LOCATION)) openAppSettings() else retry++ }.padding(horizontal = 18.dp, vertical = 10.dp),
                                )
                            } else Text(if (routing) "Đang tìm đường…" else if (route != null) "Đang vẽ bản đồ…" else "", color = C.Dim)
                        }
                }
                if (routes.isNotEmpty()) {
                    val fastest = routes.indices.filter { routes[it].first.durationS > 0 }.minByOrNull { routes[it].first.durationS }
                    val shortest = routes.indices.minByOrNull { routes[it].first.length }
                    Spacer(Modifier.height(12.dp))
                    Card {
                        routes.forEachIndexed { i, (t, via) ->
                            val km = "%.1f".format(java.util.Locale.ROOT, t.length / 1000).replace('.', ',')
                            val dur = if (t.durationS > 0) SelfNavigator.durText(Math.max(1, Math.round(t.durationS / 60).toInt())) else null
                            val tags = listOfNotNull(
                                if (routes.size > 1 && i == fastest) "Nhanh nhất" else null,
                                if (routes.size > 1 && i == shortest) "Ngắn nhất" else null,
                            )
                            Row(
                                Modifier.fillMaxWidth().clickable { sel = i }
                                    .background(if (i == sel) C.Accent.copy(alpha = 0.10f) else Color.Transparent)
                                    .padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.width(4.dp).height(40.dp).clip(RoundedCornerShape(2.dp)).background(if (i == sel) C.Accent else Color.Transparent))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(via?.let { "Qua $it" } ?: "Tuyến ${i + 1}", color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        (tags + "${t.steps.count { it.maneuver != Maneuver.ARRIVE }} lần rẽ").joinToString(" · "),
                                        color = if (tags.isNotEmpty()) C.Green else C.Dim, fontSize = 13.sp,
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    dur?.let { Text(it, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                                    Text("${km}km", color = C.Dim, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                    val t = routes[sel].first
                    ThuThiem.bannedPass(t, System.currentTimeMillis())?.let {
                        TunnelWarning(it, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
                    }
                    if (t.source == "Valhalla") Text(
                        "Đang dùng dịch vụ miễn phí, chất lượng thấp hơn." + (if (prefs.vietmapKey.isBlank()) " Nhập API Key Vietmap để có đường xe máy tốt hơn." else " Xem Nhật ký để biết vì sao."),
                        color = C.Orange, fontSize = 13.sp, lineHeight = 19.sp,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp).clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = prefs.vietmapKey.isBlank()) { sheet.value = Sheet.VIETMAP }.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                    Text(
                        "Đường của ${t.source}" + (if (t.source == "OSRM" && vehicle == "bike") " · dự phòng, theo đường ô tô" else "") +
                            (if (routes.size == 1) " · chỉ có 1 tuyến" else "") + (if (t.fromOsm) "\n© OpenStreetMap contributors" else ""),
                        color = C.Faint, fontSize = 12.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp),
                    )
                    foundAt?.let { at ->
                        val hm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date(at))
                        Row(Modifier.padding(start = 24.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Tuyến tìm lúc $hm", color = C.Faint, fontSize = 12.sp)
                            Text(
                                "Tìm lại", color = C.Accent, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(start = 4.dp).clip(RoundedCornerShape(12.dp)).clickable { retry++ }.padding(horizontal = 8.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
                // Điểm chia sẻ từ Google Maps: kèm kết quả cùng tên của dịch vụ đang chọn để đổi nếu muốn
                val gp = googlePlace
                if (gp != null && (p === gp || p in samePlaces)) {
                    SectionLabel("Điểm đến theo")
                    Card {
                        PlaceRow(gp.copy(address = "Google Maps · " + gp.address), Icons.Rounded.Map, selected = p === gp, plain = true) { if (p !== gp) picked = gp }
                        if (samePlaces.isEmpty()) Text(
                            prefs.routeKeys.current?.let { "${it.label} không tìm thấy điểm cùng tên gần đó" } ?: "Chưa có API Key Vietmap hay Goong để tìm điểm tương ứng",
                            color = C.Faint, fontSize = 13.sp, modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
                        )
                        for (g in samePlaces) {
                            val d = g.distM?.let { if (it < 1000) "cách điểm Google ${it}m · " else "cách điểm Google ${"%.1f".format(it / 1000.0).replace('.', ',')}km · " }.orEmpty()
                            PlaceRow(g.copy(address = (g.provider?.let { it.label + " · " } ?: "") + "$d${g.address}"), Icons.Rounded.Place, selected = p == g, plain = true) { if (p != g) picked = g }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            Column(Modifier.padding(bottom = 20.dp)) {
                if (forSim) PrimaryButton("Mô phỏng tuyến này", enabled = route != null) { route?.let { simulate(it) } }
                else PrimaryButton("Bắt đầu dẫn đường", enabled = route != null) {
                    val t = route ?: return@PrimaryButton
                    TripStore.set(prefs, t)
                    prefs.log("Tự dẫn đường tới ${TripStore.describe(t)}")
                    Thread { TripStore.prefetchMap(prefs, t) }.start()
                    startSelfNav()
                    picked = null; searchOpen.value = false
                }
                if (!forSim) {
                Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Đang dẫn đường thật thì không cho chạy giả lập chen vào
                if (!SelfNav.active) GridButton("Mô phỏng", Icons.Rounded.PlayArrow, C.Card2, if (route != null) C.Text else C.Dim, Modifier.weight(1f)) { route?.let { simulate(it) } }
                GridButton("Google Maps", Icons.Rounded.Map, C.Card2, C.Text, Modifier.weight(1f)) {
                    val dest = route?.dest ?: p.pos
                    if (dest == null) { Toast.makeText(this@DestinationScreen, "Chưa có tọa độ điểm đến".tr(), Toast.LENGTH_SHORT).show(); return@GridButton }
                    // Lộ trình của app vẫn dùng để vẽ bản đồ trên band khi Google Maps dẫn đường
                    route?.let { TripStore.set(prefs, it); prefs.log("Dẫn đường bằng Google Maps, bản đồ band theo lộ trình ${it.source}") }
                    if (SelfNav.active) SelfNav.stop(this@DestinationScreen)
                    val mode = if (vehicle == "car") "d" else "l"
                    val uri = android.net.Uri.parse("google.navigation:q=${dest.lat},${dest.lon}&mode=$mode")
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage("com.google.android.apps.maps"))
                        tab.intValue = 0; recentOpen.value = false
                        picked = null; searchOpen.value = false
                    } catch (e: Exception) {
                        Toast.makeText(this@DestinationScreen, "Không mở được Google Maps".tr(), Toast.LENGTH_SHORT).show()
                    }
                }
                }
                }
            }
        }
    }
}

private const val NO_PERM = "BandGo chưa có quyền Vị trí nên chưa biết bạn đang ở đâu"
private const val NO_GPS = "Chưa lấy được vị trí hiện tại: bật Vị trí (GPS) rồi thử lại"

/** @param plain giữ nguyên tên và địa chỉ (dòng địa chỉ có ghi thêm nguồn). */
@Composable
internal fun MainActivity.PlaceRow(p: Place, icon: ImageVector, onRemove: (() -> Unit)? = null, selected: Boolean = false, here: LatLon? = null, plain: Boolean = false, onClick: () -> Unit) {
    val title = if (plain) p.name else PlaceLabel.title(p.name)
    val sub = if (plain) p.address.takeIf { it != p.name }.orEmpty() else PlaceLabel.sub(p, false)
    Row(Modifier.fillMaxWidth().background(if (selected) C.Accent.copy(alpha = 0.10f) else Color.Transparent).clickable(onClick = onClick).padding(start = 18.dp, end = 6.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (selected) C.Accent else C.Dim)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) Text(sub, color = C.Dim, fontSize = 12.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        val dist = if (here != null && p.pos != null) Geo.distance(here, p.pos) else if (plain) null else p.distM?.toDouble()
        if (dist != null) Text(distLabel(dist), color = C.Dim, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
        if (onRemove != null) IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, "Bỏ $title", tint = C.Faint, modifier = Modifier.size(18.dp)) }
        else Spacer(Modifier.width(12.dp))
    }
}

/** Một nơi đã lưu ở màn tìm điểm đến. */
@Composable
internal fun MainActivity.SavedRow(s: PlaceItem, here: LatLon?, onClick: () -> Unit) =
    PlaceRow(Place(s.title, s.sub(false), s.place.pos), s.icon, here = here, plain = true, onClick = onClick)
