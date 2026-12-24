package com.jun.bandnav

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import com.jun.bandnav.ui.Icon
import androidx.compose.material3.IconButton
import com.jun.bandnav.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jun.bandnav.ui.C

// Hướng dẫn khi Mi Fitness không đồng bộ được với band sau khi dùng BandGo.

/** Mở trang thông tin ứng dụng của Mi Fitness (chỗ có nút Buộc dừng). */
internal fun MainActivity.openMiFitnessInfo() {
    val pkg = listOf("com.xiaomi.wearable", "com.mi.health").firstOrNull { packageManager.getLaunchIntentForPackage(it) != null }
    val ok = pkg != null && try {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))); true
    } catch (e: Exception) { false }
    if (!ok) Toast.makeText(this, "Không thấy Mi Fitness trên máy".tr(), Toast.LENGTH_SHORT).show()
}

/** Thẻ gợi ý trên trang chính, hiện sau lần đầu gửi chỉ dẫn lên band; bấm ✕ thì ẩn hẳn. */
@Composable
internal fun MainActivity.SyncTip() {
    prefsTick.intValue
    if (prefs.syncTip != 1) return
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Card)
            .clickable(onClickLabel = "Xem cách sửa".tr()) { sheet.value = Sheet.SYNC }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Refresh, null, tint = C.Orange, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Mi Fitness không đồng bộ?", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text("Chạm để xem cách sửa", color = C.Dim, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
        IconButton(onClick = { prefs.syncTip = 2; prefsTick.intValue++ }) { Icon(Icons.Rounded.Close, "Ẩn gợi ý", tint = C.Dim, modifier = Modifier.size(20.dp)) }
    }
    Spacer(Modifier.height(14.dp))
}

@Composable
internal fun MainActivity.SyncHelpSheet() {
    Text("Mi Fitness không đồng bộ?", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text(
        "Sau khi BandGo gửi chỉ dẫn lên band, Mi Fitness có thể vẫn báo đã kết nối nhưng không đồng bộ được. Khởi động lại Mi Fitness là được:",
        color = C.Dim, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
    )
    listOf(
        "Bấm \"Mở thông tin Mi Fitness\" bên dưới, chọn Buộc dừng",
        "Quay lại đây, bấm \"Mở Mi Fitness\"",
        "Chờ band kết nối lại rồi kéo xuống để đồng bộ",
    ).forEachIndexed { i, t ->
        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(C.Fill), contentAlignment = Alignment.Center) {
                Text("${i + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Text(t, color = C.Text, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
        }
    }
    Text(
        if (SelfNav.active) "Đang dẫn đường: nên kết thúc chuyến đi rồi hãy làm."
        else "Vẫn chưa được thì tắt rồi bật lại Bluetooth, sau đó làm lại từ bước 1.",
        color = if (SelfNav.active) C.Orange else C.Dim, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp),
    )
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SheetButton("Mở thông tin Mi Fitness", C.Fill, true, Modifier.fillMaxWidth()) { openMiFitnessInfo() }
        SheetButton("Mở Mi Fitness", C.Card2, true, Modifier.fillMaxWidth()) {
            if (!openMiFitness()) Toast.makeText(this@SyncHelpSheet, "Không mở được Mi Fitness".tr(), Toast.LENGTH_SHORT).show()
        }
    }
}
