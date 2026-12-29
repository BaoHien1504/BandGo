package com.jun.bandnav

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jun.bandnav.ui.C
import com.jun.bandnav.ui.Divider
import com.jun.bandnav.ui.Text

// Xuất / nhập nơi đã lưu. Người dùng tự chọn chỗ cất và file cần mở, app không cần quyền bộ nhớ.

@Composable
internal fun MainActivity.SavedFileButtons(canExport: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (canExport) GridButton("Xuất ra file", Icons.Rounded.FileUpload, C.Card2, C.Text, Modifier.weight(1f)) { sheet.value = Sheet.EXPORT }
        GridButton("Nhập từ file", Icons.Rounded.FileDownload, C.Card2, C.Text, Modifier.weight(1f)) {
            // Nhiều trình quản lý file không nhận ra .json nên để hiện mọi file, app tự kiểm tra nội dung
            try { openSaved.launch(arrayOf("*/*")) } catch (e: Exception) { noPicker() }
        }
    }
}

private fun MainActivity.noPicker() = Toast.makeText(this, "Máy không mở được màn chọn file".tr(), Toast.LENGTH_SHORT).show()

@Composable
internal fun MainActivity.ExportSheet() {
    Text("Xuất nơi đã lưu", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text(
        "File có địa chỉ nhà và những nơi bạn hay đến, không khóa bằng mật khẩu. Đừng gửi cho người lạ.",
        color = C.Dim, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 6.dp),
    )
    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetButton("Hủy", C.Card2, true, Modifier.weight(1f)) { sheet.value = null }
        SheetButton("Chọn chỗ lưu", C.Fill, true, Modifier.weight(1f)) {
            sheet.value = null
            val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date())
            try { createSaved.launch("BandGo-noi-da-luu-$day.json") } catch (e: Exception) { noPicker() }
        }
    }
}

/** Người dùng đã chọn chỗ cất file. */
internal fun MainActivity.writeSaved(uri: Uri) {
    val list = Saved.read(prefs.savedPlaces)
    Thread {
        val err = try {
            // "wt": ghi đè file cũ thì xóa hết nội dung cũ trước
            (contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("openOutputStream")).use { it.write(SavedFile.write(list).toByteArray()) }
            null
        } catch (e: Exception) { prefs.log("Xuất nơi đã lưu lỗi: ${e.javaClass.simpleName}"); e }
        runOnUiThread { faceRetry.value = null; faceMsg.value = if (err == null) "✓ Đã xuất ${list.size} nơi ra file" else "✗ Không ghi được file, thử chọn chỗ khác" }
    }.start()
}

/** Người dùng đã chọn file cần nhập: đọc, kiểm tra rồi mở bảng xem trước. */
internal fun MainActivity.readSaved(uri: Uri) {
    Thread {
        val r = try {
            val out = java.io.ByteArrayOutputStream()
            (contentResolver.openInputStream(uri) ?: throw java.io.IOException("openInputStream")).use { s ->
                val buf = ByteArray(16_384)
                while (true) {
                    val n = s.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > SavedFile.MAX_BYTES) throw SavedFile.BadFile("Đây không phải file nơi đã lưu của BandGo")
                }
            }
            Result.success(SavedFile.read(out.toString("UTF-8")))
        } catch (e: Exception) { Result.failure(e) }
        runOnUiThread {
            r.onSuccess { importPlan.value = SavedFile.plan(Saved.read(prefs.savedPlaces), it); sheet.value = Sheet.IMPORT }
            r.onFailure { e ->
                if (e !is SavedFile.BadFile) prefs.log("Nhập nơi đã lưu lỗi: ${e.javaClass.simpleName}")
                faceRetry.value = null
                faceMsg.value = "✗ " + ((e as? SavedFile.BadFile)?.message ?: "Không đọc được file")
            }
        }
    }.start()
}

@Composable
internal fun MainActivity.ImportSheet() {
    val plan = importPlan.value ?: return
    val now = remember(plan) { Saved.read(prefs.savedPlaces) }
    var takeHome by remember(plan) { mutableStateOf(false) }
    var takeWork by remember(plan) { mutableStateOf(false) }
    Text("Nhập nơi đã lưu", color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Text("File có ${plan.total} nơi", color = C.Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
    CountRow("Sẽ thêm", plan.add.size)
    if (plan.same > 0) { Divider(); CountRow("Đã có, bỏ qua", plan.same) }
    if (plan.bad > 0) { Divider(); CountRow("Thiếu tên hoặc sai tọa độ, bỏ qua", plan.bad) }
    if (plan.full > 0) { Divider(); CountRow("Máy đã đủ 100 nơi, bỏ qua", plan.full) }
    plan.home?.let { Divider(); SwapRow("Thay Nhà bằng nơi trong file", now.first { n -> n.kind == Saved.HOME }, it, takeHome) { v -> takeHome = v } }
    plan.work?.let { Divider(); SwapRow("Thay Công ty bằng nơi trong file", now.first { n -> n.kind == Saved.WORK }, it, takeWork) { v -> takeWork = v } }
    val n = plan.count(takeHome, takeWork)
    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetButton(if (n == 0 && plan.home == null && plan.work == null) "Đóng" else "Hủy", C.Card2, true, Modifier.weight(1f)) { sheet.value = null }
        if (n > 0 || plan.home != null || plan.work != null) SheetButton("Nhập $n nơi", C.Fill, n > 0, Modifier.weight(1f)) {
            val before = prefs.savedPlaces
            prefs.savedPlaces = Saved.write(SavedFile.apply(now, plan, takeHome, takeWork))
            sheet.value = null; prefsTick.intValue++
            noticeUndo("✓ Đã nhập $n nơi") { prefs.savedPlaces = before; prefsTick.intValue++ }
        }
    }
}

@Composable
private fun MainActivity.CountRow(text: String, n: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = C.Text, fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Text("$n nơi", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MainActivity.SwapRow(text: String, old: SavedPlace, new: SavedPlace, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text, color = C.Text, fontSize = 15.sp)
            Text("Đang lưu: ${old.sub(false)}", color = C.Dim, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))
            Text("Trong file: ${new.sub(false)}", color = C.Dim, fontSize = 12.sp, lineHeight = 17.sp)
        }
        AppSwitch(on, text, onChange)
    }
}
