package com.jun.bandnav.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Bảng màu của app: mỗi màu có bản tối và bản sáng, đổi theo [dark]. */
object C {
    var dark by mutableStateOf(true)
    private fun pick(d: Long, l: Long) = if (dark) Color(d) else Color(l)
    val Bg get() = pick(0xFF0B0B0E, 0xFFF3F5F5)
    val Card get() = pick(0xFF17171C, 0xFFFFFFFF)
    val Card2 get() = pick(0xFF202028, 0xFFE6EAEA)
    val Line get() = pick(0xFF2A2A33, 0xFFD8DEDE)
    val Text get() = pick(0xFFF2F2F5, 0xFF16181D)
    val Dim get() = pick(0xFF9A9AA6, 0xFF5A6070)
    val Faint get() = pick(0xFF8A8A96, 0xFF616777)
    /** Xanh ngọc của BandGo, cùng tông với màn hình trên band. */
    val Accent get() = pick(0xFF4FD1C0, 0xFF0B6E64)
    /** Nền xanh ngọc giống hệt trên band (sáng và tối như nhau), phần đậm hơn và chữ phụ trên nền đó. */
    val Band = Color(0xFF0D5C55)
    val BandDark = Color(0xFF074640)
    val OnBand = Color(0xFFBFE3DE)
    val BandSwitch = Color(0xFF4FD1C0)
    /** Chỉ dùng để phân biệt loại dòng trong Nhật ký. */
    val Blue get() = pick(0xFF5C9BFF, 0xFF1769E0)
    val Green get() = pick(0xFF30D158, 0xFF0F7432)
    val Orange get() = pick(0xFFFF9F0A, 0xFF924C00)
    val Red get() = pick(0xFFFF453A, 0xFFBE241A)
    /** Nền nút có chữ trắng: đậm hơn màu nhấn một chút để chữ rõ (từ 4,5:1). */
    val Fill get() = pick(0xFF0E7C70, 0xFF0D6B62)
    val FillRed get() = pick(0xFFD92D20, 0xFFBE241A)
    /** Dấu ✓ trên nền xanh lá. */
    val OnGreen get() = pick(0xFF06210F, 0xFFFFFFFF)
    /** Chữ trên nền cam. */
    val OnOrange get() = pick(0xFF1A1205, 0xFFFFFFFF)
    /** Chữ xanh nhỏ trên nền xanh nhạt. */
    val AccentText get() = pick(0xFF7FE0D3, 0xFF0A5F56)
    /** Công tắc đang bật: cùng màu với nút chọn. */
    val SwitchOn get() = Fill
    /** Vạch kéo ở đầu bảng trượt. */
    val Handle get() = pick(0xFF3A3A44, 0xFFC3C8D2)
    /** Nền thanh thông báo nổi. */
    val Notice get() = pick(0xFF2A2A33, 0xFFFFFFFF)
}

/** Chế độ giao diện app. */
object AppTheme { const val SYSTEM = 0; const val LIGHT = 1; const val DARK = 2 }

/** Kiểu chữ mặc định của Material giãn chữ 0,5sp và cố định dòng cao 24sp, làm chữ dễ tràn dòng: bỏ cả hai. */
private fun TextStyle.tight() = copy(letterSpacing = 0.sp, lineHeight = TextUnit.Unspecified)

private val AppTypography = Typography().run {
    copy(
        bodyLarge = bodyLarge.tight(), bodyMedium = bodyMedium.tight(), bodySmall = bodySmall.tight(),
        labelLarge = labelLarge.tight(), labelMedium = labelMedium.tight(), labelSmall = labelSmall.tight(),
    )
}

@Composable
fun BandNavTheme(mode: Int, content: @Composable () -> Unit) {
    val dark = when (mode) { AppTheme.LIGHT -> false; AppTheme.DARK -> true; else -> isSystemInDarkTheme() }
    // Đặt trước khi vẽ nội dung, nên cả màn hình dùng cùng một bảng màu ngay lần vẽ đầu
    if (C.dark != dark) C.dark = dark
    val base = if (dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(
        colorScheme = base.copy(
            primary = C.Accent,
            onPrimary = Color.White,
            secondary = C.Green,
            background = C.Bg,
            onBackground = C.Text,
            surface = C.Card,
            onSurface = C.Text,
            surfaceVariant = C.Card2,
            onSurfaceVariant = C.Dim,
            surfaceContainer = C.Card,
            surfaceContainerHigh = C.Card2,
            outline = C.Line,
            error = C.Red,
        ),
        typography = AppTypography,
        content = content,
    )
}
