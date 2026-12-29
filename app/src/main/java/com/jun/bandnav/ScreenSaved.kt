package com.jun.bandnav

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jun.bandnav.ui.C
import com.jun.bandnav.ui.Icon
import com.jun.bandnav.ui.Text

// Nơi đã lưu: thẻ Đã lưu / Gần đây, nút Lưu và bảng đặt tên.

internal fun savedIcon(kind: String): ImageVector = when (kind) {
    Saved.HOME -> Icons.Rounded.Home
    Saved.WORK -> Icons.Rounded.Work
    else -> Icons.Rounded.Bookmark
}

/** Một dòng trong danh sách: nơi đã lưu ([saved] khác null) hoặc nơi gần đây. */
internal class PlaceItem(val place: Place, val saved: SavedPlace?) {
    val icon: ImageVector get() = saved?.let { savedIcon(it.kind) } ?: Icons.Rounded.History
    val title: String get() = saved?.name ?: PlaceLabel.title(place.name)
    fun sub(near: Boolean): String = saved?.sub(near) ?: PlaceLabel.sub(place, near)
}

internal fun MainActivity.savedItems() = Saved.read(prefs.savedPlaces).map { PlaceItem(it.toPlace(), it) }
internal fun MainActivity.recentItems() = Places.recent(prefs).map { PlaceItem(it, null) }

/** Thẻ đang chọn. Chưa chọn lần nào thì có nơi đã lưu, hoặc chưa có gì cả, là mở Đã lưu. */
internal fun MainActivity.savedTab(): Boolean = when (prefs.placeTab) {
    "saved" -> true
    "recent" -> false
    else -> prefs.savedPlaces.length > 2 || Places.recent(prefs).isEmpty()
}

@Composable
internal fun MainActivity.PlaceTabs(saved: Boolean, modifier: Modifier = Modifier, onPick: (Boolean) -> Unit) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        for (s in listOf(true, false)) {
            val on = s == saved
            Text(
                if (s) "Đã lưu" else "Gần đây", color = if (on) Color.White else C.Dim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(if (on) C.Fill else Color.Transparent)
                    .selectable(on, role = Role.Tab) { prefs.placeTab = if (s) "saved" else "recent"; onPick(s) }.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

/** Nút Lưu / Đã lưu ở màn Xem trước lộ trình. */
@Composable
internal fun MainActivity.SaveButton(spot: Place) {
    prefsTick.intValue
    val saved = Saved.find(Saved.read(prefs.savedPlaces), spot) != null
    Row(
        Modifier.heightIn(min = 42.dp).clip(RoundedCornerShape(21.dp)).background(C.Card2)
            .clickable { saveTarget.value = spot; sheet.value = Sheet.SAVE }.padding(start = 11.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, null, tint = C.Accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (saved) "Đã lưu" else "Lưu", color = C.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Lưu, đổi tên hoặc bỏ lưu một nơi. */
@Composable
internal fun MainActivity.SaveSheet() {
    val spot = saveTarget.value ?: return
    val pos = spot.pos ?: return
    val list = remember(spot) { Saved.read(prefs.savedPlaces) }
    val old = remember(spot) { Saved.find(list, spot) }
    val from = old?.from ?: spot.name
    val address = old?.address ?: spot.address
    var kind by remember(spot) { mutableStateOf(old?.kind ?: Saved.OTHER) }
    var name by remember(spot) { mutableStateOf(old?.takeIf { it.kind == Saved.OTHER }?.name ?: PlaceLabel.title(from)) }
    Text(if (old == null) "Lưu địa điểm" else "Sửa nơi đã lưu", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text(
        listOf(PlaceLabel.title(from), PlaceLabel.sub(Place(from, address, pos), false)).filter { it.isNotBlank() }.joinToString(", "),
        color = C.Dim, fontSize = 13.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((k, t) in listOf(Saved.HOME to "Nhà", Saved.WORK to "Công ty", Saved.OTHER to "Nơi khác")) {
            val on = k == kind
            val fg = if (on) Color.White else C.Text
            Column(
                Modifier.weight(1f).heightIn(min = 66.dp).clip(RoundedCornerShape(18.dp)).background(if (on) C.Fill else C.Card2)
                    .selectable(on, role = Role.RadioButton) { kind = k }.padding(horizontal = 4.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Icon(savedIcon(k), null, tint = fg, modifier = Modifier.size(22.dp))
                Text(t, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
    if (kind == Saved.OTHER) {
        Text("Tên gọi", color = C.Dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
        OutlinedTextField(
            value = name, onValueChange = { name = it.replace('\n', ' ').take(40) }, singleLine = true,
            textStyle = TextStyle(fontSize = 16.sp, color = C.Text),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.Accent, unfocusedBorderColor = C.Line, cursorColor = C.Accent),
            shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth(),
        )
    } else list.firstOrNull { it.kind == kind && it != old }?.let {
        // Mỗi máy một Nhà, một Công ty: nói trước nơi sắp bị thay
        Text("Sẽ thay nơi đang lưu: ${it.sub(false)}", color = C.Orange, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 12.dp))
    }
    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (old != null) SheetButton("Bỏ lưu", C.Card2, true, Modifier.weight(1f)) {
            val before = prefs.savedPlaces
            prefs.savedPlaces = Saved.write(Saved.read(before).filter { it != old })
            sheet.value = null; prefsTick.intValue++
            noticeUndo("✓ Đã bỏ ${old.name}") { prefs.savedPlaces = before; prefsTick.intValue++ }
        }
        SheetButton("Lưu", C.Fill, kind != Saved.OTHER || name.isNotBlank(), Modifier.weight(1f)) {
            val label = when (kind) { Saved.HOME -> "Nhà"; Saved.WORK -> "Công ty"; else -> name.trim() }
            prefs.savedPlaces = Saved.write(Saved.put(Saved.read(prefs.savedPlaces), SavedPlace(kind, label, from, address, old?.pos ?: pos), old))
            sheet.value = null; prefsTick.intValue++
            faceRetry.value = null
            faceMsg.value = "✓ Đã lưu nơi này"
        }
    }
}
