package com.jun.bandnav.band

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom

/**
 * Phiên làm việc với band Xiaomi qua SPP (Bluetooth classic), không phụ thuộc Android:
 * nhận byte từ socket qua [feed], gửi byte ra qua [send]. Nhờ vậy chạy thử được với band giả lập.
 *
 * Trình tự (theo Gadgetbridge, AGPL-3.0):
 *  1. Hỏi phiên bản giao thức (gói v1, kênh 0).
 *  2. Nếu band trả >= 2: mở phiên SPP v2 (gói session config), chờ band trả lời.
 *  3. Bắt tay: gửi nonce điện thoại -> nhận nonce + HMAC của band -> kiểm tra -> gửi bước 3.
 *  4. Band xác nhận -> phiên đã mã hóa, có thể gửi lệnh protobuf.
 */
class XiaomiSession(
    private val secretKey: ByteArray,
    private val phoneModel: String,
    private val phoneApi: Int,
    private val region: String,
    private val send: (ByteArray) -> Unit,
    private val log: (String) -> Unit,
    private val listener: Listener,
    private val random: SecureRandom = SecureRandom(),
) {
    interface Listener {
        fun onAuthenticated(protocolVersion: Int)
        fun onAuthFailed(reason: String)
        fun onCommand(type: Int, subtype: Int, cmd: PbMessage)
        fun onAck(seq: Int) {}
    }

    enum class State { IDLE, WAIT_VERSION, WAIT_SESSION, WAIT_NONCE, WAIT_AUTH, READY, FAILED }

    var state = State.IDLE
        private set
    var protocolVersion = 0
        private set

    private val buffer = ByteArrayOutputStream()
    private val phoneNonce = ByteArray(16)
    private var keys: XiaomiCrypto.SessionKeys? = null

    private var v2Seq = 0

    /** Số thứ tự gói v2 sẽ dùng cho lần gửi kế tiếp. */
    val nextSeq: Int @Synchronized get() = v2Seq and 0xFF
    private var v1Frame = 0
    private var v1EncCounter = 0

    // ---------------- Bắt đầu ----------------

    @Synchronized
    fun start() {
        state = State.WAIT_VERSION
        log("→ Hỏi phiên bản giao thức")
        send(encodeV1(rawChannel = CH1_VERSION, flags = 0xC0, opCode = 0, serial = 0, dataType = 0, payload = ByteArray(0)))
    }

    /** Gọi khi chờ phiên bản quá lâu: coi như giao thức v1. */
    @Synchronized
    fun onVersionTimeout() {
        if (state != State.WAIT_VERSION) return
        log("Band không trả lời phiên bản, thử giao thức v1")
        protocolVersion = 1
        startHandshake()
    }

    @Synchronized
    fun feed(data: ByteArray) {
        buffer.write(data)
        while (true) {
            val buf = buffer.toByteArray()
            if (buf.isEmpty()) return
            val consumed = when {
                buf[0] == V1_PRE[0] -> parseV1(buf)
                buf[0] == V2_PRE[0] -> parseV2(buf)
                else -> {
                    val next = (1 until buf.size).firstOrNull { buf[it] == V1_PRE[0] || buf[it] == V2_PRE[0] } ?: buf.size
                    log("Bỏ qua $next byte không nhận ra")
                    next
                }
            }
            if (consumed == 0) return
            val rest = buf.copyOfRange(consumed, buf.size)
            buffer.reset()
            buffer.write(rest)
        }
    }

    /** Band đã trả lời là đóng phiên xong. */
    @Volatile var stopped = false
        private set

    /** Báo band là đã xong việc, trước khi đóng kết nối. @return false nếu không cần / không gửi được. */
    @Synchronized
    fun stopSession(): Boolean {
        if (state != State.READY || protocolVersion < 2) return false
        log("→ Đóng phiên")
        send(encodeV2(TYPE_SESSION, v2Seq++ and 0xFF, byteArrayOf(OP_STOP_REQUEST.toByte())))
        return true
    }

    /** Gửi một lệnh protobuf đã mã hóa (chỉ sau khi xác thực). */
    @Synchronized
    fun sendCommand(type: Int, subtype: Int, body: (PbWriter.() -> Unit)? = null) {
        check(state == State.READY) { "chưa xác thực" }
        val w = PbWriter().uint(1, type).uint(2, subtype)
        body?.invoke(w)
        sendProtobuf(w.toByteArray(), encrypted = true)
    }

    /**
     * Gửi một gói dữ liệu lớn (kênh "mass", dùng để chuyển file). Trả về số thứ tự gói v2
     * để chờ band xác nhận, hoặc -1 với giao thức v1 (không có xác nhận).
     */
    @Synchronized
    fun sendData(chunk: ByteArray): Int {
        check(state == State.READY) { "chưa xác thực" }
        val k = keys!!
        return if (protocolVersion >= 2) {
            val seq = v2Seq++ and 0xFF
            val payload = byteArrayOf(CH2_DATA.toByte(), OP2_PLAIN.toByte()) + chunk
            send(encodeV2(TYPE_DATA, seq, payload))
            seq
        } else {
            val enc = XiaomiCrypto.ccmEncrypt(k.encryptionKey, XiaomiCrypto.ccmNonce(k.encryptionNonce, 0), chunk)
            send(encodeV1(CH1_MASS, 0x80, 2, v1Frame++ and 0xFF, DT1_ENCRYPTED, enc))
            -1
        }
    }

    // ---------------- Gói v1 ----------------

    private fun parseV1(buf: ByteArray): Int {
        if (buf.size < 3) return 0
        if (!(buf[1] == V1_PRE[1] && buf[2] == V1_PRE[2])) return 1
        if (buf.size < 11) return 0
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        bb.position(3)
        val channel = bb.get().toInt() and 0x0F
        bb.get() // flags
        val len = bb.short.toInt() and 0xFFFF
        val total = len + 8
        if (buf.size < total) return 0
        if (len < 3 || buf[total - 1] != V1_EPI) {
            log("Gói v1 lỗi định dạng")
            return 1
        }
        bb.get() // opcode
        bb.get() // serial
        val dataType = bb.get().toInt() and 0xFF
        val payload = ByteArray(len - 3)
        bb.get(payload)
        handleV1(channel, dataType, payload)
        return total
    }

    private fun handleV1(channel: Int, dataType: Int, payload: ByteArray) {
        if (channel == CH1_VERSION) {
            val v = payload.firstOrNull()?.toInt()?.and(0xFF) ?: 0
            log("← Phiên bản giao thức: ${if (payload.isEmpty()) "?" else XiaomiCrypto.hex(payload)}")
            if (state != State.WAIT_VERSION) return
            if (v >= 2) {
                protocolVersion = 2
                state = State.WAIT_SESSION
                log("→ Mở phiên SPP v2")
                send(encodeV2(TYPE_SESSION, 0, SESSION_START))
            } else {
                protocolVersion = 1
                startHandshake()
            }
            return
        }
        if (channel == CH1_PROTO_RX || channel == CH1_PROTO_TX) {
            val plain = if (dataType == DT1_ENCRYPTED) {
                val k = keys ?: run { log("Nhận gói mã hóa khi chưa có khóa"); return }
                try {
                    XiaomiCrypto.ccmDecrypt(k.decryptionKey, XiaomiCrypto.ccmNonce(k.decryptionNonce, 0), payload)
                } catch (e: Exception) {
                    log("Không giải mã được gói v1: ${e.message}")
                    return
                }
            } else payload
            handleProtobuf(plain)
        }
    }

    private fun encodeV1(rawChannel: Int, flags: Int, opCode: Int, serial: Int, dataType: Int, payload: ByteArray): ByteArray {
        val bb = ByteBuffer.allocate(11 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        bb.put(V1_PRE)
        bb.put((rawChannel and 0x0F).toByte())
        bb.put(flags.toByte())
        bb.putShort((payload.size + 3).toShort())
        bb.put(opCode.toByte()); bb.put(serial.toByte()); bb.put(dataType.toByte())
        bb.put(payload)
        bb.put(V1_EPI)
        return bb.array()
    }

    // ---------------- Gói v2 ----------------

    private fun parseV2(buf: ByteArray): Int {
        if (buf.size < 2) return 0
        if (buf[1] != V2_PRE[1]) return 1
        if (buf.size < 8) return 0
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        bb.position(2)
        val type = bb.get().toInt() and 0x0F
        val seq = bb.get().toInt() and 0xFF
        val len = bb.short.toInt() and 0xFFFF
        val crc = bb.short.toInt() and 0xFFFF
        val total = 8 + len
        if (buf.size < total) return 0
        val payload = buf.copyOfRange(8, total)
        if (crc16Arc(payload) != crc) {
            log("Gói v2 sai checksum, bỏ qua")
            return total
        }
        when (type) {
            TYPE_SESSION -> {
                val op = payload.firstOrNull()?.toInt()?.and(0xFF)
                if (op == OP_STOP_RESPONSE) { stopped = true; log("← Band đã đóng phiên"); return total }
                log("← Band mở phiên v2 (opcode $op)")
                if (state == State.WAIT_SESSION) startHandshake()
            }
            TYPE_DATA -> {
                send(encodeV2(TYPE_ACK, seq, ByteArray(0)))
                if (payload.size < 2) return total
                val channel = payload[0].toInt() and 0x0F
                val op = payload[1].toInt() and 0xFF
                val body = payload.copyOfRange(2, payload.size)
                if (channel == CH2_PROTOBUF) {
                    val plain = if (op == OP2_ENCRYPTED) {
                        val k = keys ?: run { log("Nhận gói mã hóa khi chưa có khóa"); return total }
                        XiaomiCrypto.aesCtr(k.decryptionKey, body)
                    } else body
                    handleProtobuf(plain)
                }
            }
            TYPE_ACK -> listener.onAck(seq)
            else -> log("Gói v2 loại $type chưa hỗ trợ")
        }
        return total
    }

    private fun encodeV2(type: Int, seq: Int, payload: ByteArray): ByteArray {
        val bb = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        bb.put(V2_PRE)
        bb.put((type and 0x0F).toByte())
        bb.put((seq and 0xFF).toByte())
        bb.putShort(payload.size.toShort())
        bb.putShort(crc16Arc(payload).toShort())
        bb.put(payload)
        return bb.array()
    }

    // ---------------- Protobuf & bắt tay ----------------

    private fun sendProtobuf(bytes: ByteArray, encrypted: Boolean) {
        val k = keys
        if (protocolVersion >= 2) {
            val body = if (encrypted) XiaomiCrypto.aesCtr(k!!.encryptionKey, bytes) else bytes
            val payload = byteArrayOf(CH2_PROTOBUF.toByte(), (if (encrypted) OP2_ENCRYPTED else OP2_PLAIN).toByte()) + body
            send(encodeV2(TYPE_DATA, v2Seq++ and 0xFF, payload))
        } else {
            val payload: ByteArray
            val dataType: Int
            if (encrypted) {
                val counter = ++v1EncCounter
                val enc = XiaomiCrypto.ccmEncrypt(k!!.encryptionKey, XiaomiCrypto.ccmNonce(k.encryptionNonce, counter), bytes)
                payload = ByteBuffer.allocate(enc.size + 2).order(ByteOrder.LITTLE_ENDIAN).putShort(counter.toShort()).put(enc).array()
                dataType = DT1_ENCRYPTED
            } else {
                payload = bytes
                dataType = DT1_AUTH
            }
            send(encodeV1(CH1_PROTO_TX, 0x80, 2, v1Frame++ and 0xFF, dataType, payload))
        }
    }

    private fun startHandshake() {
        state = State.WAIT_NONCE
        random.nextBytes(phoneNonce)
        log("→ Bắt tay: gửi nonce (giao thức v$protocolVersion)")
        val cmd = PbWriter().uint(1, AUTH_TYPE).uint(2, AUTH_NONCE)
            .message(3, PbWriter().message(30, PbWriter().bytes(1, phoneNonce)))
        sendProtobuf(cmd.toByteArray(), encrypted = false)
    }

    private fun handleProtobuf(bytes: ByteArray) {
        val cmd = try { Pb.parse(bytes) } catch (e: Exception) {
            log("Không đọc được lệnh: ${e.message}"); return
        }
        val type = cmd.uint(1)?.toInt() ?: return
        val subtype = cmd.uint(2)?.toInt() ?: 0
        if (type == AUTH_TYPE) {
            handleAuth(subtype, cmd)
            return
        }
        listener.onCommand(type, subtype, cmd)
    }

    private fun handleAuth(subtype: Int, cmd: PbMessage) {
        val auth = cmd.message(3)
        when (subtype) {
            AUTH_NONCE -> {
                if (state != State.WAIT_NONCE) return
                val wn = auth?.message(31)
                val watchNonce = wn?.bytes(1)
                val watchHmac = wn?.bytes(2)
                if (watchNonce == null || watchHmac == null) {
                    fail("Band không gửi nonce"); return
                }
                val k = XiaomiCrypto.deriveKeys(secretKey, phoneNonce, watchNonce)
                val expect = XiaomiCrypto.hmacSha256(k.decryptionKey, watchNonce, phoneNonce)
                if (!expect.contentEquals(watchHmac)) {
                    fail(WRONG_KEY); return
                }
                keys = k
                log("← Band chấp nhận nonce, khóa phiên đã tạo")
                val info = PbWriter()
                    .uint(1, 0)
                    .float(2, phoneApi.toFloat())
                    .string(3, phoneModel)
                    .uint(4, 224)
                    .string(5, region)
                    .toByteArray()
                val encryptedNonces = XiaomiCrypto.hmacSha256(k.encryptionKey, phoneNonce, watchNonce)
                val encryptedInfo = XiaomiCrypto.ccmEncrypt(k.encryptionKey, XiaomiCrypto.ccmNonce(k.encryptionNonce, 0), info)
                val step3 = PbWriter().uint(1, AUTH_TYPE).uint(2, AUTH_STEP3)
                    .message(3, PbWriter().message(32, PbWriter().bytes(1, encryptedNonces).bytes(2, encryptedInfo)))
                state = State.WAIT_AUTH
                log("→ Bắt tay bước 3")
                sendProtobuf(step3.toByteArray(), encrypted = false)
            }
            AUTH_STEP3 -> {
                if (state != State.WAIT_AUTH) return
                val status = cmd.uint(100)
                if (status != null && status != 0L) {
                    fail("Band từ chối xác thực (status=$status)"); return
                }
                state = State.READY
                log("✓ Đã xác thực, kênh đã mã hóa")
                listener.onAuthenticated(protocolVersion)
            }
            else -> log("Lệnh xác thực lạ: $subtype")
        }
    }

    private fun fail(reason: String) {
        state = State.FAILED
        log("✗ $reason")
        listener.onAuthFailed(reason)
    }

    companion object {
        const val WRONG_KEY = "Khóa không đúng với band này. Lấy file log mới từ Mi Fitness hoặc chọn khóa khác."
        val V1_PRE = byteArrayOf(0xBA.toByte(), 0xDC.toByte(), 0xFE.toByte())
        const val V1_EPI: Byte = 0xEF.toByte()
        val V2_PRE = byteArrayOf(0xA5.toByte(), 0xA5.toByte())

        const val CH1_VERSION = 0
        const val CH1_PROTO_RX = 1
        const val CH1_PROTO_TX = 2
        const val CH1_MASS = 5
        const val DT1_ENCRYPTED = 1
        const val DT1_AUTH = 2

        const val TYPE_ACK = 1
        const val OP_STOP_REQUEST = 3
        const val OP_STOP_RESPONSE = 4
        const val TYPE_SESSION = 2
        const val TYPE_DATA = 3
        const val CH2_PROTOBUF = 1
        const val CH2_DATA = 2
        const val OP2_PLAIN = 1
        const val OP2_ENCRYPTED = 2

        const val AUTH_TYPE = 1
        const val AUTH_NONCE = 26
        const val AUTH_STEP3 = 27

        /** Cấu hình phiên v2, chép từ gói của app chính thức (qua Gadgetbridge). */
        val SESSION_START = byteArrayOf(
            1,
            1, 3, 0, 1, 0, 0,
            2, 2, 0, 0, 0xFC.toByte(),
            3, 2, 0, 0x20, 0,
            4, 2, 0x10, 0x27,
        )

        /** CRC-16/ARC. */
        fun crc16Arc(data: ByteArray): Int {
            var crc = 0
            for (b in data) {
                crc = crc xor (b.toInt() and 0xFF)
                repeat(8) {
                    crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
                }
            }
            return crc and 0xFFFF
        }
    }
}
