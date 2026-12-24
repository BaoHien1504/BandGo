package com.jun.bandnav

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Mã hóa khóa band và API Key trước khi ghi xuống máy (AES-256-GCM).
 * Chìa mã hóa nằm trong Android Keystore, không lấy ra được, nên chép file cài đặt sang máy khác cũng vô dụng.
 *
 * Giá trị đã mã hóa bắt đầu bằng [TAG]; giá trị không có đầu này là chữ thường của bản cũ, vẫn đọc được.
 */
internal object Vault {
    const val TAG = "ks1:"
    private const val ALIAS = "bandgo_secrets"
    private const val IV = 12

    /** Chìa mã hóa; thay được khi kiểm thử. */
    internal var key: () -> SecretKey = ::keystoreKey
    @Volatile private var cached: SecretKey? = null
    /** Đã giải mã rồi thì nhớ lại: giao diện đọc khóa nhiều lần mỗi giây. Chỉ nằm trong bộ nhớ của app. */
    private val opened = ConcurrentHashMap<String, String>()

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build(),
        )
        return gen.generateKey()
    }

    @Synchronized private fun secret(): SecretKey = cached ?: key().also { cached = it }

    /** @param name tên mục, gắn vào bản mã để không tráo được mục này sang mục khác. */
    fun seal(name: String, plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, secret())
        c.updateAAD(name.toByteArray())
        val body = c.doFinal(plain.toByteArray())
        return TAG + Base64.getEncoder().encodeToString(c.iv + body)
    }

    fun open(name: String, stored: String): String {
        if (!stored.startsWith(TAG)) return stored
        opened["$name|$stored"]?.let { return it }
        val b = Base64.getDecoder().decode(stored.substring(TAG.length))
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, b, 0, IV))
        c.updateAAD(name.toByteArray())
        return String(c.doFinal(b, IV, b.size - IV)).also { opened["$name|$stored"] = it }
    }

    /** Mã hóa rồi mở thử lại; máy nào Keystore hỏng thì trả null. */
    private fun sealChecked(name: String, plain: String): String? = try {
        seal(name, plain).takeIf { open(name, it) == plain }
    } catch (e: Exception) { null }

    @Synchronized fun put(sp: SharedPreferences, name: String, plain: String) {
        // Keystore của máy bị hỏng: vẫn lưu được để app dùng bình thường, như các bản trước
        sp.edit().putString(name, if (plain.isEmpty()) "" else sealChecked(name, plain) ?: plain).apply()
    }

    /** Mã hóa các khóa còn để chữ thường từ bản cũ. Chỉ thay khi bản mã mở lại được đúng. @return số khóa đã đổi. */
    @Synchronized fun migrate(sp: SharedPreferences, names: Collection<String>): Int {
        var n = 0
        for (name in names) {
            val old = sp.getString(name, "").orEmpty()
            if (old.isEmpty() || old.startsWith(TAG)) continue
            val sealed = sealChecked(name, old) ?: continue
            if (sp.edit().putString(name, sealed).commit()) n++
        }
        return n
    }
}
