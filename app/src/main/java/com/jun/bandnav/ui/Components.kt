package com.jun.bandnav.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.jun.bandnav.tr
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ScreenTitle(text: String, sub: String? = null) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 14.dp)) {
        Text(text, color = C.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (sub != null) Text(sub, color = C.Dim, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

/** Đầu trang có nút quay lại, dùng chung cho mọi trang con. */
@Composable
fun BackTitle(text: String, end: (@Composable () -> Unit)? = null, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Quay lại", tint = C.Text, modifier = Modifier.size(24.dp)) }
        // Có nút bên phải thì chữ nhỏ hơn một chút cho vừa máy hẹp
        Text(text, color = C.Text, fontSize = if (end == null) 22.sp else 20.sp, fontWeight = FontWeight.Bold, maxLines = if (end == null) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        end?.invoke()
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(
        text, color = C.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp),
    )
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(C.Card),
        content = content,
    )
}

@Composable
fun IconBubble(icon: ImageVector, tint: Color) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(C.Card2),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp)) }
}

@Composable
fun Divider(start: androidx.compose.ui.unit.Dp = 0.dp) {
    Box(Modifier.padding(start = start).fillMaxWidth().height(1.dp).background(C.Card2))
}

@Composable
fun SettingRow(
    icon: ImageVector,
    title: String,
    value: String? = null,
    valueColor: Color = C.Dim,
    sub: String? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (enabled) C.Text else C.Faint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) C.Text else C.Faint, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
            if (sub != null) Text(sub, color = C.Dim, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
        }
        if (value != null) {
            Text(
                value, color = valueColor, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp)); trailing()
        } else if (onClick != null) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = C.Faint, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun SwitchRow(icon: ImageVector, title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val name = title.tr()
    SettingRow(icon, title, sub = sub, trailing = {
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier.semantics { contentDescription = name },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = C.SwitchOn,
                uncheckedThumbColor = C.Dim,
                uncheckedTrackColor = C.Card2,
                uncheckedBorderColor = C.Line,
            ),
        )
    }, onClick = { onChange(!checked) })
}

@Composable
fun StatusChip(text: String, color: Color) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, color = C.Dim, fontSize = 12.sp)
    }
}

@Composable
fun PrimaryButton(text: String, busy: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val bg = if (enabled) C.Fill else C.Card2
    Box(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(27.dp))
            .background(bg)
            .clickable(enabled = enabled && !busy, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (busy) {
                androidx.compose.material3.CircularProgressIndicator(
                    color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(text, color = if (enabled) Color.White else C.Faint, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun GhostButton(text: String, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .border(1.dp, C.Line, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = C.Text, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

/** Hình minh họa Mi Band 9 Pro: thân bo tròn, màn hình có đường đi + mũi tên rẽ. */
@Composable
fun BandIllustration(modifier: Modifier = Modifier, glow: Color = C.Accent) {
    Canvas(modifier.size(width = 76.dp, height = 128.dp)) {
        val w = size.width
        val h = size.height
        val bodyW = w * 0.82f
        val bodyH = h * 0.62f
        val left = (w - bodyW) / 2
        val top = (h - bodyH) / 2
        // dây đeo
        val strapW = bodyW * 0.62f
        val strapBrush = Brush.verticalGradient(listOf(Color(0xFF26262E), Color(0xFF15151A)))
        drawRoundRect(strapBrush, Offset((w - strapW) / 2, 0f), Size(strapW, top + 8f), CornerRadius(10f, 10f))
        drawRoundRect(strapBrush, Offset((w - strapW) / 2, top + bodyH - 8f), Size(strapW, h - top - bodyH + 8f), CornerRadius(10f, 10f))
        // thân
        drawRoundRect(Color(0xFF3A3A44), Offset(left, top), Size(bodyW, bodyH), CornerRadius(26f, 26f))
        val inset = 5.dp.toPx()
        val sl = left + inset
        val st = top + inset
        val sw = bodyW - inset * 2
        val sh = bodyH - inset * 2
        drawRoundRect(Color(0xFF07080B), Offset(sl, st), Size(sw, sh), CornerRadius(20f, 20f))
        // đường trên màn hình
        val road = Color(0xFF3A4150)
        drawLine(road, Offset(sl + sw * 0.1f, st + sh * 0.42f), Offset(sl + sw * 0.9f, st + sh * 0.42f), strokeWidth = 4f, cap = StrokeCap.Round)
        drawLine(road, Offset(sl + sw * 0.5f, st + sh * 0.1f), Offset(sl + sw * 0.5f, st + sh * 0.9f), strokeWidth = 5f, cap = StrokeCap.Round)
        val route = Path().apply {
            moveTo(sl + sw * 0.5f, st + sh * 0.88f)
            lineTo(sl + sw * 0.5f, st + sh * 0.42f)
            lineTo(sl + sw * 0.78f, st + sh * 0.42f)
        }
        drawPath(route, glow, style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val ax = sl + sw * 0.86f
        val ay = st + sh * 0.42f
        drawPath(Path().apply {
            moveTo(ax, ay); lineTo(ax - 11f, ay - 8f); lineTo(ax - 11f, ay + 8f); close()
        }, glow)
        drawCircle(Color.White, 3.5f, Offset(sl + sw * 0.5f, st + sh * 0.42f))
    }
}
