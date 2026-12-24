package com.jun.bandnav

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Ngôn ngữ hiển thị. Trong app mọi câu vẫn là tiếng Việt, chỉ dịch ngay lúc hiện ra (xem [Translator]). */
object I18n {
    const val SYSTEM = 0
    const val VIETNAMESE = 1
    const val ENGLISH = 2
    val NAMES = listOf("Theo máy", "Tiếng Việt", "English")

    /** null = tiếng Việt, không cần dịch. Đổi giá trị này thì mọi chữ trên màn hình vẽ lại. */
    private var translator by mutableStateOf<Translator?>(null)
    val english: Boolean get() = translator != null

    /** Đọc lại lựa chọn ngôn ngữ; gọi khi mở app, khi đổi trong Cài đặt và khi máy đổi ngôn ngữ. */
    fun apply(ctx: Context) {
        val en = when (Prefs(ctx).language) {
            VIETNAMESE -> false
            ENGLISH -> true
            // Lấy ngôn ngữ của máy, không phải của app
            else -> android.content.res.Resources.getSystem().configuration.locales[0].language != "vi"
        }
        if (en == english) return
        translator = if (!en) null else try {
            ctx.assets.open("en.tsv").bufferedReader().use { Translator(it.readLines()) }
        } catch (e: Exception) { null }
    }

    fun t(s: String): String = translator?.t(s) ?: s
}

/** Chữ để hiện cho người dùng, theo ngôn ngữ đang chọn. Đừng dùng kết quả để so sánh hay lưu lại. */
fun String.tr(): String = I18n.t(this)

class BandGoApp : Application() {
    override fun onCreate() {
        super.onCreate(); I18n.apply(this); Sim.cleanUp(this)
        Thread { try { Prefs(this).protectKeys() } catch (_: Exception) {} }.start()
    }
    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); I18n.apply(this) }
}
