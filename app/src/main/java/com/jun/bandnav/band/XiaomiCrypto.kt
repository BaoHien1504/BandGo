package com.jun.bandnav.band

import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Mã hóa của giao thức Xiaomi (tham khảo Gadgetbridge, AGPL-3.0):
 * - Bắt tay: HMAC-SHA256 tạo khóa phiên từ auth key + 2 nonce.
 * - Gói SPP v2: AES-CTR, IV = chính khóa.
 * - Thông tin thiết bị lúc bắt tay: AES-CCM, tag 4 byte.
 */
object XiaomiCrypto {

    class SessionKeys(
        val decryptionKey: ByteArray, // band -> điện thoại
        val encryptionKey: ByteArray, // điện thoại -> band
        val decryptionNonce: ByteArray,
        val encryptionNonce: ByteArray,
    )

    fun hmacSha256(key: ByteArray, vararg parts: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        for (p in parts) mac.update(p)
        return mac.doFinal()
    }

    fun deriveKeys(secretKey: ByteArray, phoneNonce: ByteArray, watchNonce: ByteArray): SessionKeys {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(phoneNonce + watchNonce, "HmacSHA256"))
        val prk = mac.doFinal(secretKey)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val label = "miwear-auth".toByteArray(Charsets.US_ASCII)
        val output = ByteArray(64)
        var tmp = ByteArray(0)
        var counter: Byte = 1
        var i = 0
        while (i < output.size) {
            mac.update(tmp)
            mac.update(label)
            mac.update(counter)
            tmp = mac.doFinal()
            var j = 0
            while (j < tmp.size && i < output.size) { output[i++] = tmp[j++] }
            counter++
        }
        return SessionKeys(
            decryptionKey = output.copyOfRange(0, 16),
            encryptionKey = output.copyOfRange(16, 32),
            decryptionNonce = output.copyOfRange(32, 36),
            encryptionNonce = output.copyOfRange(36, 40),
        )
    }

    fun aesCtr(key: ByteArray, data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/CTR/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(key))
        return c.doFinal(data)
    }

    /** Nonce 12 byte cho CCM: nonce phiên (4) + 0 (4) + bộ đếm (4), little-endian. */
    fun ccmNonce(sessionNonce: ByteArray, counter: Int): ByteArray =
        ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .put(sessionNonce).putInt(0).putInt(counter).array()

    private fun aesBlock(key: ByteArray): Cipher =
        Cipher.getInstance("AES/ECB/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES")) }

    /** AES-CCM (RFC 3610), không có dữ liệu phụ, tag [tagLen] byte. Trả về bản mã + tag. */
    fun ccmEncrypt(key: ByteArray, nonce: ByteArray, plain: ByteArray, tagLen: Int = 4): ByteArray {
        val aes = aesBlock(key)
        val tag = ccmMac(aes, nonce, plain, tagLen)
        val out = ByteArray(plain.size + tagLen)
        ccmCtr(aes, nonce, plain, out)
        val s0 = aes.doFinal(ctrBlock(nonce, 0))
        for (k in 0 until tagLen) out[plain.size + k] = (tag[k].toInt() xor s0[k].toInt()).toByte()
        return out
    }

    fun ccmDecrypt(key: ByteArray, nonce: ByteArray, data: ByteArray, tagLen: Int = 4): ByteArray {
        require(data.size >= tagLen) { "dữ liệu CCM quá ngắn" }
        val aes = aesBlock(key)
        val cipherLen = data.size - tagLen
        val plain = ByteArray(cipherLen)
        ccmCtr(aes, nonce, data.copyOfRange(0, cipherLen), plain)
        val s0 = aes.doFinal(ctrBlock(nonce, 0))
        val tag = ccmMac(aes, nonce, plain, tagLen)
        for (k in 0 until tagLen) {
            if ((tag[k].toInt() xor s0[k].toInt()).toByte() != data[cipherLen + k]) {
                throw SecurityException("CCM: sai mã xác thực")
            }
        }
        return plain
    }

    private fun ctrBlock(nonce: ByteArray, counter: Int): ByteArray {
        val l = 15 - nonce.size
        val b = ByteArray(16)
        b[0] = (l - 1).toByte()
        System.arraycopy(nonce, 0, b, 1, nonce.size)
        var c = counter
        for (k in 15 downTo 16 - l) { b[k] = (c and 0xFF).toByte(); c = c ushr 8 }
        return b
    }

    private fun ccmCtr(aes: Cipher, nonce: ByteArray, input: ByteArray, output: ByteArray) {
        var i = 0
        var counter = 1
        while (i < input.size) {
            val ks = aes.doFinal(ctrBlock(nonce, counter++))
            val n = minOf(16, input.size - i)
            for (k in 0 until n) output[i + k] = (input[i + k].toInt() xor ks[k].toInt()).toByte()
            i += n
        }
    }

    private fun ccmMac(aes: Cipher, nonce: ByteArray, plain: ByteArray, tagLen: Int): ByteArray {
        val l = 15 - nonce.size
        val b0 = ByteArray(16)
        b0[0] = ((((tagLen - 2) / 2) shl 3) or (l - 1)).toByte()
        System.arraycopy(nonce, 0, b0, 1, nonce.size)
        var len = plain.size
        for (k in 15 downTo 16 - l) { b0[k] = (len and 0xFF).toByte(); len = len ushr 8 }
        var x = aes.doFinal(b0)
        var i = 0
        while (i < plain.size) {
            val blk = ByteArray(16)
            val n = minOf(16, plain.size - i)
            System.arraycopy(plain, i, blk, 0, n)
            for (k in 0 until 16) blk[k] = (blk[k].toInt() xor x[k].toInt()).toByte()
            x = aes.doFinal(blk)
            i += n
        }
        return x.copyOf(tagLen)
    }

    fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    fun parseKey(text: String): ByteArray? {
        val t = text.trim().removePrefix("0x").removePrefix("0X")
        if (t.length != 32 || !t.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        return ByteArray(16) { t.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}
