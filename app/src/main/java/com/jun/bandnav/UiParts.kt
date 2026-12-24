package com.jun.bandnav

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.WarningAmber
import com.jun.bandnav.ui.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import com.jun.bandnav.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jun.bandnav.band.BandLink
import com.jun.bandnav.ui.C

// Nút, chip và các mẩu giao diện dùng chung giữa các màn.

internal sealed class LinkState {
    data object Idle : LinkState()
    data object Running : LinkState()
    data class Ok(val info: BandLink.BandInfo) : LinkState()
    data class Error(val message: String) : LinkState()
}

/** Cảnh báo giờ cấm xe máy ở hầm Thủ Thiêm. */
@Composable
internal fun MainActivity.TunnelWarning(at: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Orange.copy(alpha = 0.14f)).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Icon(Icons.Rounded.WarningAmber, null, tint = C.Orange, modifier = Modifier.padding(top = 1.dp).size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text("Tuyến này qua hầm Thủ Thiêm khoảng $at. Hầm cấm xe máy từ 23h đến 4h.", color = C.Text, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun MainActivity.SheetButton(text: String, color: Color, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(if (enabled) color else C.Card2).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (!enabled) C.Dim else if (color == C.Fill) Color.White else C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
}

/** Dãy lựa chọn nằm ngang, chọn một. */
@Composable
internal fun MainActivity.Segments(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Card2).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(if (on) C.Fill else Color.Transparent).selectable(on, role = Role.RadioButton) { onSelect(i) }.padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = if (on) Color.White else C.Text, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1) }
        }
    }
}

internal fun MainActivity.agoText(at: Long): String {
    val sec = ((System.currentTimeMillis() - at) / 1000).coerceAtLeast(0)
    return if (sec < 60) "$sec giây" else if (sec < 3600) "${sec / 60} phút" else "${sec / 3600} giờ"
}

/** Đường chim bay, dạng "~4,6km". */
internal fun MainActivity.distLabel(m: Double) = "~" + if (m < 1000) "${(m / 10).toInt() * 10}m" else "%.1fkm".format(java.util.Locale.ROOT, m / 1000).replace('.', ',')

@Composable
internal fun MainActivity.AppSwitch(checked: Boolean, name: String? = null, onChange: (Boolean) -> Unit) {
    val label = name?.tr()
    Switch(
        checked = checked, onCheckedChange = onChange,
        modifier = if (label == null) Modifier else Modifier.semantics { contentDescription = label },
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White, checkedTrackColor = C.SwitchOn,
            uncheckedThumbColor = C.Dim, uncheckedTrackColor = C.Card2, uncheckedBorderColor = C.Line,
        ),
    )
}

/** Hỏi lại trước khi xóa thứ không lấy lại được. */
@Composable
internal fun MainActivity.ConfirmDialog(title: String, text: String, yes: String, onDismiss: () -> Unit, onYes: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = C.Card,
        title = { Text(title, color = C.Text) },
        text = { Text(text, color = C.Dim, fontSize = 14.sp, lineHeight = 20.sp) },
        confirmButton = { TextButton(onClick = { onDismiss(); onYes() }) { Text(yes, color = C.Red) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy", color = C.Dim) } },
    )
}

@Composable
internal fun MainActivity.SecondaryButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(25.dp)).background(C.Card2).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
}

@Composable
internal fun MainActivity.PrimaryButton(text: String, busy: Boolean = false, enabled: Boolean = true, color: Color = C.Fill, onClick: () -> Unit) {
    if (color == C.Fill) {
        com.jun.bandnav.ui.PrimaryButton(text, busy, enabled, onClick)
    } else {
        Box(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(27.dp)).background(color).clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
internal fun MainActivity.Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text, color = if (selected) Color.White else C.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
        maxLines = 2, textAlign = TextAlign.Center,
        modifier = modifier.clip(RoundedCornerShape(20.dp)).background(if (selected) C.Fill else C.Card2)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
    )
}

/** Nút chọn cỡ nhỏ cho cột hẹp. */
@Composable
internal fun MainActivity.SmallChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text, color = if (selected) Color.White else C.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium,
        maxLines = 2, textAlign = TextAlign.Center,
        modifier = modifier.clip(RoundedCornerShape(20.dp)).background(if (selected) C.Fill else C.Card2)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 2.dp, vertical = 9.dp),
    )
}

@Composable
internal fun MainActivity.GridButton(text: String, icon: ImageVector, bg: Color, fg: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 50.dp).clip(RoundedCornerShape(25.dp)).background(bg).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}
