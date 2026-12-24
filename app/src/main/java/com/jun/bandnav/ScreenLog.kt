package com.jun.bandnav

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.IconButton
import androidx.compose.ui.text.style.TextAlign
import java.time.LocalDate
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
import com.jun.bandnav.ui.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jun.bandnav.ui.C
import com.jun.bandnav.ui.Card

// Trang Nhật ký.

internal sealed class LogRow(val key: String) {
    class Day(key: String, val title: String, val sub: String) : LogRow(key)
    class Head(key: String, val text: String) : LogRow(key)
    class Item(val e: LogEvent, val first: Boolean, val last: Boolean) : LogRow("e${e.id}")
}

/** Các dòng của trang Nhật ký: ngày → chuyến → việc, mới nhất ở trên. */
internal fun MainActivity.logRows(groups: List<LogGroup>, oneDay: Boolean, keep: (LogEvent) -> Boolean): List<LogRow> {
    val today = java.time.LocalDate.now()
    val names = listOf("Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy", "Chủ Nhật")
    val out = ArrayList<LogRow>()
    var day: java.time.LocalDate? = null
    var any = false
    for (g in groups.asReversed()) {
        val ev = g.events.filter(keep).asReversed()
        if (ev.isEmpty()) continue
        val id = ev.first().id
        if (!any || g.date != day) {
            any = true; day = g.date
            val d = g.date
            if (d == null) out += LogRow.Day("d$id", "Trước đây", "Nhật ký bản cũ, không lưu ngày")
            // Xem một ngày thì tên ngày đã có ở thanh chọn ngày
            else if (!oneDay) {
                val wd = names[d.dayOfWeek.value - 1]
                val dm = "%02d/%02d".format(java.util.Locale.ROOT, d.dayOfMonth, d.monthValue)
                out += when (d) {
                    today -> LogRow.Day("d$id", "Hôm nay", "$wd, $dm")
                    today.minusDays(1) -> LogRow.Day("d$id", "Hôm qua", "$wd, $dm")
                    else -> LogRow.Day("d$id", "$wd, $dm", if (d.year != today.year) "${d.year}" else "")
                }
            }
        }
        out += LogRow.Head("g$id", if (!g.trip) "Khác" else (g.dest?.let { "Chuyến tới ${PlaceLabel.title(it)}" } ?: "Chuyến đi") + " · ${g.span}")
        ev.forEachIndexed { i, e -> out += LogRow.Item(e, i == 0, i == ev.lastIndex) }
    }
    return out
}

/** Nội dung trang Nhật ký đã dựng sẵn cho một khoảng ngày: mỗi bộ lọc một danh sách. [sign] đổi khi có dòng mới hoặc sang ngày. */
internal class LogView(
    val from: LocalDate, val to: LocalDate, val sign: String, val rows: List<List<LogRow>>, val trips: Int, val errors: Int, val days: List<LocalDate>,
)

/** Khoảng ngày đang xem; chưa chọn gì là hôm nay (tự sang ngày mới). */
internal fun MainActivity.logRangeNow(): Pair<LocalDate, LocalDate> = logRange.value ?: LocalDate.now().let { it to it }

/**
 * Dựng nội dung trang Nhật ký ngoài luồng vẽ; chưa có gì mới thì trả lại bản đang có.
 * Giữ bản dựng trong [MainActivity.logView] để mở tab là hiện ngay, không trống một nhịp rồi mới đổ danh sách vào.
 */
internal suspend fun MainActivity.loadLog(from: LocalDate, to: LocalDate): LogView = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
    val today = LocalDate.now()
    val old = logView?.takeIf { it.from == from && it.to == to }
    // Ngày cũ không đổi nữa: khỏi đọc lại mỗi khi có dòng mới của hôm nay
    val fixed = "$today|${LogStore.version}"
    if (old != null && to < today && old.sign == fixed) return@withContext old
    val lines = LogStore.read(applicationContext, from, to)
    val sign = if (to < today) fixed else "$fixed|${lines.size}|${lines.lastOrNull()}"
    old?.takeIf { it.sign == sign } ?: run {
        val gs = LogBook.build(lines, java.time.LocalDateTime.now().toEpochSecond(java.time.ZoneOffset.UTC))
        val filters = listOf<(LogEvent) -> Boolean>({ true }, { it.drive }, { it.band }, { it.level == LogLevel.ERROR })
        LogView(
            from, to, sign, filters.map { logRows(gs, from == to, it) }, gs.count { it.trip },
            gs.sumOf { g -> g.events.count { it.level == LogLevel.ERROR } }, LogStore.days(applicationContext),
        ).also { logView = it }
    }
}

private fun countText(trips: Int, errors: Int) =
    listOfNotNull(if (trips > 0) "$trips chuyến" else null, if (errors > 0) "$errors lỗi" else null).joinToString(" · ").ifBlank { "Không có chuyến đi" }

/** Thanh chọn ngày: lùi / tới, chạm giữa để mở lịch. */
@Composable
private fun MainActivity.LogDateBar(from: LocalDate, to: LocalDate, view: LogView?) {
    val today = LocalDate.now()
    val days = view?.days.orEmpty()
    fun go(r: Pair<LocalDate, LocalDate>) { logRange.value = if (r.first == today && r.second == today) null else r }
    val prev = LogRange.prev(from, to, days)
    val next = LogRange.next(from, to, days, today)
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).fillMaxWidth().height(56.dp).clip(RoundedCornerShape(20.dp)).background(C.Card),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(48.dp).fillMaxHeight().clickable(enabled = prev != null) { prev?.let { go(it) } }, contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Lùi", tint = if (prev != null) C.Text else C.Line, modifier = Modifier.size(24.dp))
        }
        Box(Modifier.width(1.dp).height(28.dp).background(C.Line))
        Row(
            Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = "Chọn ngày".tr()) { sheet.value = Sheet.LOG_DAYS }.padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.CalendarMonth, null, tint = C.AccentText, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(LogRange.label(from, to, today), color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                // Đang tải khoảng mới: đừng ghi số của khoảng cũ
                Text(if (view != null && view.from == from && view.to == to) countText(view.trips, view.errors) else "Đang đọc…", color = C.Dim, fontSize = 12.sp, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = C.Dim, modifier = Modifier.size(18.dp))
        }
        Box(Modifier.width(1.dp).height(28.dp).background(C.Line))
        Box(Modifier.width(48.dp).fillMaxHeight().clickable(enabled = next != null) { next?.let { go(it) } }, contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Tới", tint = if (next != null) C.Text else C.Line, modifier = Modifier.size(24.dp))
        }
    }
}

/** Lịch chọn một ngày hoặc một khoảng ngày. */
@Composable
internal fun MainActivity.LogDaysSheet() {
    val today = LocalDate.now()
    val now = logRangeNow()
    var a by remember { mutableStateOf(now.first) }
    var b by remember { mutableStateOf(now.second) }
    /** Vừa chạm ngày đầu, chạm thêm một ngày nữa sẽ thành khoảng. */
    var second by remember { mutableStateOf(false) }
    var month by remember { mutableStateOf(java.time.YearMonth.from(now.second)) }
    var days by remember { mutableStateOf(logView?.days.orEmpty()) }
    val stats = remember { androidx.compose.runtime.mutableStateMapOf<LocalDate, LogStore.DayStat>() }
    LaunchedEffect(Unit) {
        days = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { LogStore.days(applicationContext) }
        for (d in days.asReversed()) stats[d] = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { LogStore.stat(applicationContext, d) }
    }
    val has = remember(days) { days.toHashSet() }
    Text("Chọn ngày", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Row(Modifier.padding(top = 12.dp).fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((label, back, len) in listOf(Triple("Hôm nay", 0L, 1L), Triple("Hôm qua", 1L, 1L), Triple("3 ngày", 0L, 3L), Triple("7 ngày", 0L, 7L), Triple("30 ngày", 0L, 30L))) {
            val t = today.minusDays(back); val f = t.minusDays(len - 1)
            Chip(label, a == f && b == t) { a = f; b = t; second = false; month = java.time.YearMonth.from(t) }
        }
    }
    val first = java.time.YearMonth.from(days.firstOrNull() ?: today)
    val last = java.time.YearMonth.from(today)
    Row(Modifier.padding(top = 10.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { month = month.minusMonths(1) }, enabled = month > first) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Tháng trước", tint = if (month > first) C.Text else C.Line) }
        Text("Tháng ${month.monthValue}, ${month.year}", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        IconButton(onClick = { month = month.plusMonths(1) }, enabled = month < last) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Tháng sau", tint = if (month < last) C.Text else C.Line) }
    }
    Row(Modifier.fillMaxWidth()) {
        for (w in listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN")) Text(w, color = C.Dim, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
    }
    val lead = month.atDay(1).dayOfWeek.value - 1
    for (week in 0 until 6) Row(Modifier.fillMaxWidth().height(48.dp)) {
        for (col in 0 until 7) {
            val n = week * 7 + col - lead + 1
            if (n < 1 || n > month.lengthOfMonth()) { Spacer(Modifier.weight(1f)); continue }
            val d = month.atDay(n)
            val on = d in has
            val end = d == a || d == b
            Box(Modifier.weight(1f).fillMaxHeight().clickable(enabled = on) {
                if (second && d != a) { if (d < a) a = d else b = d; second = false } else { a = d; b = d; second = true }
            }, contentAlignment = Alignment.Center) {
                // Dải nối giữa hai đầu khoảng
                if (a != b && d in a..b) Row(Modifier.fillMaxWidth().height(42.dp)) {
                    Box(Modifier.weight(1f).fillMaxHeight().background(if (d == a) Color.Transparent else C.Accent.copy(alpha = 0.2f)))
                    Box(Modifier.weight(1f).fillMaxHeight().background(if (d == b) Color.Transparent else C.Accent.copy(alpha = 0.2f)))
                }
                Column(
                    Modifier.size(42.dp).clip(CircleShape).background(if (end) C.Fill else Color.Transparent),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Text("$n", color = if (end) Color.White else if (on) C.Text else C.Faint, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
                    Box(Modifier.padding(top = 2.dp).size(5.dp).clip(CircleShape).background(when {
                        !on -> Color.Transparent
                        end -> Color.White
                        (stats[d]?.errors ?: 0) > 0 -> C.Red
                        else -> C.Dim
                    }))
                }
            }
        }
    }
    Row(Modifier.padding(top = 4.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(C.Dim)); Text("có nhật ký", color = C.Dim, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp, end = 16.dp))
        Box(Modifier.size(6.dp).clip(CircleShape).background(C.Red)); Text("có lỗi", color = C.Dim, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
    }
    val inside = days.filter { it in a..b }
    val trips = if (inside.all { it in stats }) inside.sumOf { stats[it]!!.trips } else null
    Row {
        SheetButton("Xem ${LogRange.label(a, b, today)}" + (trips?.let { " · $it chuyến" } ?: ""), C.Fill, true, Modifier.weight(1f)) {
            logRange.value = if (a == today && b == today) null else a to b
            sheet.value = null
        }
    }
}

@Composable
internal fun MainActivity.LogScreen() {
    val tick = logTick.intValue
    resumeTick.intValue
    val (from, to) = logRangeNow()
    var view by remember { mutableStateOf(logView) }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    var filter by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var askClear by remember { mutableStateOf(false) }
    /** Sắp gửi (hoặc chép, nếu true) khoảng ngày này: hỏi có kèm địa điểm không. */
    var send by remember { mutableStateOf<Triple<LocalDate, LocalDate, Boolean>?>(null) }
    LaunchedEffect(tick, from, to) {
        // Lúc đang gửi có hàng chục dòng mỗi giây: gom lại rồi mới đọc. Đổi ngày thì đọc ngay
        val moved = view?.let { it.from != from || it.to != to } ?: true
        if (!moved) kotlinx.coroutines.delay(200)
        view = loadLog(from, to)
        if (moved) list.scrollToItem(0)
    }
    val errors = view?.errors ?: 0
    val rows = view?.rows?.get(filter).orEmpty()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Nhật ký", color = C.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box {
                CircleAction(Icons.Rounded.IosShare, "Chia sẻ nhật ký") { menu = true }
                androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = C.Card2) {
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Gửi phần đang xem", color = C.Text) }, onClick = { menu = false; send = Triple(from, to, false) })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Gửi tất cả các ngày", color = C.Text) }, onClick = { menu = false; send = Triple(LocalDate.MIN, LocalDate.MAX, false) })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Chép 1.000 dòng mới nhất", color = C.Text) }, onClick = { menu = false; send = Triple(from, to, true) })
                }
            }
            Spacer(Modifier.width(8.dp))
            CircleAction(Icons.Rounded.DeleteOutline, "Xóa nhật ký") { askClear = true }
        }
        LogDateBar(from, to, view)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Tất cả", "Dẫn đường", "Band", if (errors > 0) "Lỗi · $errors" else "Lỗi").forEachIndexed { i, label -> Chip(label, filter == i) { filter = i } }
        }
        // Khoảng hở cố định dưới hàng nút lọc; cuộn xuống thì nội dung mờ dần ở mép trên chứ không chạm vào nút
        Box(Modifier.padding(top = 8.dp).fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            if (view != null && rows.isEmpty()) item(key = "empty") {
Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val today = LocalDate.now()
                    Text(if (filter != 0) "Không có mục nào." else if (from == today && to == today) "Hôm nay chưa có gì." else "Không có nhật ký trong khoảng này.", color = C.Dim, fontSize = 14.sp)
                    val near = view?.days?.lastOrNull { it < from }
                    if (filter == 0 && near != null) Text(
                        "Xem ${LogRange.label(near, near, today)}", color = C.Accent, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).clickable { logRange.value = near to near }.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }
            items(rows, key = { it.key }) { row ->
                when (row) {
                    is LogRow.Day -> Row(Modifier.padding(start = 4.dp, top = 16.dp)) {
                        Text(row.title, color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.alignByBaseline())
                        if (row.sub.isNotBlank()) Text(row.sub, color = C.Dim, fontSize = 13.sp, modifier = Modifier.alignByBaseline().padding(start = 8.dp))
                    }
                    is LogRow.Head -> Text(row.text, color = C.Dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 8.dp))
                    is LogRow.Item -> LogItem(row)
                }
            }
        }
        if (list.canScrollBackward) Box(
            Modifier.fillMaxWidth().height(16.dp).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(C.Bg, C.Bg.copy(alpha = 0f)))),
        )
        }
    }
    send?.let { (f, t, copy) ->
        var places by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { send = null },
            containerColor = C.Card,
            title = { Text(if (copy) "Chép nhật ký" else "Gửi nhật ký", color = C.Text) },
            text = {
                Column {
                    Text("Tên nơi đến, tên đường và tọa độ được thay bằng •••. Nhật ký không có khóa band hay API Key.", color = C.Dim, fontSize = 14.sp, lineHeight = 20.sp)
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Kèm địa điểm", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text("Chỉ bật khi cần dò lỗi đường đi", color = C.Dim, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                        AppSwitch(places, "Kèm địa điểm") { places = it }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { send = null; if (copy) copyLog(f, t, places) else shareLog(f, t, places) }) { Text(if (copy) "Chép" else "Gửi") } },
            dismissButton = { TextButton(onClick = { send = null }) { Text("Hủy", color = C.Dim) } },
        )
    }
    if (askClear) AlertDialog(
        onDismissRequest = { askClear = false },
        containerColor = C.Card,
        title = { Text("Xóa nhật ký?", color = C.Text) },
        text = { Text("Xóa phần đang xem (${LogRange.label(from, to, LocalDate.now())}) hay xóa hết mọi ngày? Không lấy lại được.", color = C.Dim, fontSize = 14.sp, lineHeight = 20.sp) },
        confirmButton = {
            fun wipe(f: LocalDate, t: LocalDate) { askClear = false; Thread { LogStore.delete(applicationContext, f, t) }.start() }
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { wipe(from, to) }) { Text("Xóa phần đang xem", color = C.Red) }
                TextButton(onClick = { logRange.value = null; wipe(LocalDate.MIN, LocalDate.MAX) }) { Text("Xóa hết", color = C.Red) }
                TextButton(onClick = { askClear = false }) { Text("Hủy", color = C.Dim) }
            }
        },
    )
}

@Composable
internal fun MainActivity.CircleAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(C.Card).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = C.Text, modifier = Modifier.size(22.dp))
    }
}

@Composable
internal fun MainActivity.LogItem(row: LogRow.Item) {
    val e = row.e
    val top = if (row.first) 20.dp else 0.dp
    val bottom = if (row.last) 20.dp else 0.dp
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom)).background(C.Card)) {
        if (!row.first) Box(Modifier.fillMaxWidth().height(1.dp).background(C.Card2))
        Row(
            Modifier.fillMaxWidth().background(if (e.level == LogLevel.ERROR) C.Red.copy(alpha = 0.14f) else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            Text(e.time, color = C.Dim, fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline().width(46.dp))
            Box(
                Modifier.padding(top = 7.dp).size(8.dp).clip(CircleShape).background(
                    when (e.level) { LogLevel.OK -> C.Green; LogLevel.ERROR -> C.Red; LogLevel.DRIVE -> C.Blue; LogLevel.INFO -> C.Dim },
                ),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).alignByBaseline()) {
                Text(simName(e.title), color = C.Text, fontSize = 15.sp, lineHeight = 20.sp)
                e.sub?.let { Text(simName(it), color = C.Dim, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 1.dp)) }
            }
        }
    }
}

/** Nhật ký lưu chữ "Chạy thử", trên màn hình gọi chung là mô phỏng. */
private fun simName(s: String) = if (I18n.english) s else s.replace("Chạy thử", "Mô phỏng").replace("chạy thử", "mô phỏng")

/** Một dòng nhật ký để gửi đi: giữ giờ ở đầu, phần chữ theo ngôn ngữ đang chọn. */
private fun logLine(s: String): String {
    if (!I18n.english) return s
    val msg = LogBook.parseLine(s)?.msg ?: return s
    return s.removeSuffix(msg) + msg.tr()
}

internal fun MainActivity.copyLog(from: LocalDate, to: LocalDate, places: Boolean) {
    try {
        val text = LogStore.read(applicationContext, from, to).takeLast(1000).let { if (places) it else LogPrivacy.hide(it) }.asReversed().joinToString("\n") { logLine(it) }
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("BandGo", text))
        Toast.makeText(this, "Đã chép nhật ký".tr(), Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        Toast.makeText(this, "Không chép được, hãy chọn Gửi phần đang xem".tr(), Toast.LENGTH_LONG).show()
    }
}

/** Ghi nhật ký ra file .txt tạm rồi mở bảng chia sẻ của Android. */
internal fun MainActivity.shareLog(from: LocalDate, to: LocalDate, places: Boolean) {
    Thread {
        try {
            val dir = java.io.File(cacheDir, "log").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val name = if (from == LocalDate.MIN) "tat-ca" else if (from == to) "$from" else "${from}_$to"
            val f = java.io.File(dir, "BandGo-nhat-ky-$name.txt")
            f.writeText(LogStore.read(applicationContext, from, to).let { if (places) it else LogPrivacy.hide(it) }.asReversed().joinToString("\n") { logLine(it) })
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", f)
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri("", uri)
            val chooser = Intent.createChooser(send, "Gửi nhật ký BandGo".tr())
                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, ShareActivity::class.java)))
            runOnUiThread { startActivity(chooser) }
        } catch (e: Exception) {
            runOnUiThread { Toast.makeText(this, "Không gửi được nhật ký: ${e.message}".tr(), Toast.LENGTH_LONG).show() }
        }
    }.start()
}
