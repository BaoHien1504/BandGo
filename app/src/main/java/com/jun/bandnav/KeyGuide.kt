package com.jun.bandnav

import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.jun.bandnav.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jun.bandnav.ui.C
import com.jun.bandnav.ui.Card
import kotlinx.coroutines.launch

// Hướng dẫn lấy khóa band có hình minh họa. Hình vẽ đơn giản, không chép giao diện hay logo của Mi Fitness.

internal val KEY_STEPS = listOf(
    "Tắt rồi bật lại Bluetooth" to "Chờ band báo đã kết nối, để file log có khóa.",
    "Vào Hồ sơ" to "Trong Mi Fitness, mở tab Hồ sơ rồi chọn \"Giới thiệu ứng dụng này\".",
    "Bấm vào logo 10 lần" to "Bấm liên tục cho tới khi hiện hộp thoại.",
    "Bấm OK rồi quay lại đây" to "Bấm \"Chọn file log\", chọn file mới nhất trong thư mục wearablelog.",
)

/** Chọn file log, mở sẵn ở thư mục Mi Fitness lưu log (không có thư mục đó thì máy tự mở chỗ mặc định). */
internal class OpenBandLog : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(
            DocumentsContract.EXTRA_INITIAL_URI,
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download/wearablelog"),
        )
}

internal fun MainActivity.openBluetoothSettings() {
    try { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } catch (e: Exception) {
        Toast.makeText(this, "Không mở được cài đặt Bluetooth".tr(), Toast.LENGTH_SHORT).show()
    }
}

@Composable
internal fun MainActivity.KeyGuide(pager: PagerState) {
    val scope = rememberCoroutineScope()
    val page = pager.currentPage
    Card {
        HorizontalPager(pager) { i ->
            Column {
                Box(Modifier.fillMaxWidth().height(236.dp).background(C.Accent.copy(alpha = 0.14f)).clipToBounds(), contentAlignment = Alignment.TopCenter) {
                    // Hình giữ nguyên cỡ chữ, không phóng theo cỡ chữ của máy
                    val d = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(d.density, 1f)) { KeyPicture(i) }
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 6.dp)) {
                    Box(Modifier.size(26.dp).clip(CircleShape).background(C.Fill), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(KEY_STEPS[i].first, color = C.Text, fontSize = 16.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
                        Text(KEY_STEPS[i].second, color = C.Dim, fontSize = 14.sp, lineHeight = 20.sp)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            GuideLink("Trước", page > 0) { scope.launch { pager.animateScrollToPage(page - 1) } }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KEY_STEPS.indices.forEach { Box(Modifier.width(if (it == page) 18.dp else 7.dp).height(7.dp).clip(CircleShape).background(if (it == page) C.Accent else C.Line)) }
            }
            Spacer(Modifier.weight(1f))
            GuideLink("Sau", page < KEY_STEPS.lastIndex) { scope.launch { pager.animateScrollToPage(page + 1) } }
        }
    }
}

@Composable
private fun GuideLink(text: String, on: Boolean, onClick: () -> Unit) {
    Text(
        text, color = if (on) C.Accent else C.Faint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = on, onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

// Màu riêng của hình, giống nhau ở giao diện sáng và tối
private val Ink = Color(0xFF22252E)
private val Soft = Color(0xFF6B7180)
private val Bar = Color(0xFFDDE0E8)
private val Mark = Color(0xFFFF9F2E)
private val OnMark = Color(0xFF241300)

@Composable
private fun PText(t: String, size: Int = 12, color: Color = Ink, bold: Boolean = false, modifier: Modifier = Modifier) =
    Text(t, color = color, fontSize = size.sp, lineHeight = (size + 4).sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, modifier = modifier)

@Composable
private fun PBar(w: Dp) = Box(Modifier.width(w).height(7.dp).clip(CircleShape).background(Bar))

@Composable
private fun PRow(mark: Boolean = false, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.padding(bottom = 7.dp).fillMaxWidth().height(34.dp).clip(shape).background(Color.White)
            .then(if (mark) Modifier.border(2.5.dp, Mark, shape) else Modifier).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun PBadge(t: String, x: Dp, y: Dp) = Text(
    t, color = OnMark, fontSize = 12.sp, fontWeight = FontWeight.Bold,
    modifier = Modifier.offset(x, y).clip(CircleShape).background(Mark).padding(horizontal = 10.dp, vertical = 3.dp),
)

/** Khung điện thoại 210 dp, phần dưới bị cắt bởi mép hình. Lề trên 20 dp, viền 5 dp. */
@Composable
private fun PPhone(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    Box(Modifier.padding(top = 20.dp).width(210.dp).height(216.dp).clip(shape).background(Color(0xFF0B0B0E)).padding(start = 5.dp, end = 5.dp, top = 5.dp)) {
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(topStart = 19.dp, topEnd = 19.dp)).background(Color(0xFFF1F3F8))) { content() }
    }
}

@Composable
private fun PLogo(size: Dp, mark: Boolean) {
    val shape = RoundedCornerShape(size / 3.4f)
    Box(Modifier.size(size).clip(shape).background(Bar).then(if (mark) Modifier.border(2.5.dp, Mark, shape) else Modifier), contentAlignment = Alignment.Center) {
        if (mark) PText("Logo", bold = true)
    }
}

@Composable
private fun KeyPicture(i: Int) {
    Box(Modifier.width(290.dp).height(236.dp), contentAlignment = Alignment.TopCenter) {
        PPhone {
            when (i) {
                0 -> Column(Modifier.padding(horizontal = 12.dp, vertical = 14.dp)) {
                    PText("Bluetooth", 14, bold = true, modifier = Modifier.padding(bottom = 10.dp))
                    PRow(true) {
                        PText("Bluetooth", bold = true, modifier = Modifier.weight(1f))
                        Box(Modifier.width(32.dp).height(18.dp).clip(CircleShape).background(Color(0xFF2E7DFF)).padding(2.dp), contentAlignment = Alignment.CenterEnd) {
                            Box(Modifier.size(14.dp).clip(CircleShape).background(Color.White))
                        }
                    }
                    PText("Thiết bị đã ghép", color = Soft, modifier = Modifier.padding(start = 2.dp, top = 6.dp, bottom = 6.dp))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White).padding(horizontal = 10.dp, vertical = 7.dp)) {
                        PText("Smart Band 9 Pro", bold = true)
                        PText("Đã kết nối", color = Color(0xFF16803C))
                    }
                }
                1 -> Column(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).padding(start = 12.dp, end = 12.dp, top = 12.dp)) {
                        Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(30.dp).clip(CircleShape).background(Bar)); Spacer(Modifier.width(9.dp)); PBar(76.dp)
                        }
                        PRow { PBar(90.dp) }
                        PRow(true) { PText("Giới thiệu ứng dụng này", bold = true) }
                    }
                    Row(Modifier.fillMaxWidth().height(44.dp).background(Color.White), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        PBar(34.dp); PBar(34.dp)
                        PText("Hồ sơ", bold = true, modifier = Modifier.border(2.5.dp, Mark, RoundedCornerShape(9.dp)).padding(horizontal = 10.dp, vertical = 5.dp))
                    }
                }
                2 -> Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    PText("Giới thiệu ứng dụng này", 13, bold = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(14.dp))
                    PLogo(64.dp, true)
                    PText("Mi Fitness", bold = true, modifier = Modifier.padding(top = 8.dp, bottom = 14.dp))
                    PRow { PBar(80.dp) }
                    PRow { PBar(100.dp) }
                }
                else -> Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        PLogo(44.dp, false); PText("Mi Fitness", bold = true, modifier = Modifier.padding(top = 6.dp))
                    }
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                    Column(Modifier.align(Alignment.BottomCenter).padding(8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(12.dp)) {
                        PText("Tập tin nhật ký được chuyển đến …/Download/wearablelog")
                        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f).height(32.dp).clip(CircleShape).background(Bar), contentAlignment = Alignment.Center) { PText("Hủy", bold = true) }
                            Box(Modifier.weight(1f).height(32.dp).clip(CircleShape).background(Mark), contentAlignment = Alignment.Center) { PText("OK", color = OnMark, bold = true) }
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
            when (i) {
                0 -> PBadge("Tắt → Bật", 0.dp, 38.dp)
                1 -> { PBadge("1", 0.dp, 203.dp); PBadge("2", 0.dp, 123.dp) }
                2 -> PBadge("Bấm 10 lần", (-2).dp, 68.dp)
            }
        }
    }
}
