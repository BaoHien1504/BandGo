package com.jun.bandnav.band

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Cầu nối giữa [XiaomiSession] (nhận byte từ luồng đọc) và các tác vụ chạy tuần tự
 * như cài app: lưu các lệnh band gửi tới vào hàng đợi để chờ theo loại/phân loại.
 */
class SessionIo(private val logger: (String) -> Unit) : BandIo, XiaomiSession.Listener {
    lateinit var session: XiaomiSession

    private val inbox = LinkedBlockingQueue<Triple<Int, Int, PbMessage>>()
    private val acks = ConcurrentHashMap.newKeySet<Int>()
    private val ackLock = Object()

    @Volatile var authResult: Pair<Boolean, String>? = null
        private set
    private val authLock = Object()

    // ---- XiaomiSession.Listener ----
    override fun onAuthenticated(protocolVersion: Int) {
        synchronized(authLock) { authResult = true to "v$protocolVersion"; authLock.notifyAll() }
    }

    override fun onAuthFailed(reason: String) {
        synchronized(authLock) { authResult = false to reason; authLock.notifyAll() }
    }

    override fun onCommand(type: Int, subtype: Int, cmd: PbMessage) {
        inbox.put(Triple(type, subtype, cmd))
    }

    override fun onAck(seq: Int) {
        synchronized(ackLock) { acks.add(seq); ackLock.notifyAll() }
    }

    @Volatile private var dead = false
    override val alive: Boolean get() = !dead

    /** Kết nối ngắt: báo cho mọi chỗ đang chờ dừng ngay thay vì đợi hết thời gian. */
    fun failNow(reason: String) {
        dead = true
        inbox.put(POISON)
        synchronized(ackLock) { ackLock.notifyAll() }
        onAuthFailed(reason)
    }

    fun awaitAuth(timeoutMs: Long): Pair<Boolean, String>? {
        val end = System.currentTimeMillis() + timeoutMs
        synchronized(authLock) {
            while (authResult == null) {
                val left = end - System.currentTimeMillis()
                if (left <= 0) break
                authLock.wait(left)
            }
            return authResult
        }
    }

    // ---- BandIo ----
    override fun command(type: Int, subtype: Int, body: (PbWriter.() -> Unit)?) =
        session.sendCommand(type, subtype, body)

    override fun await(type: Int, subtype: Int, timeoutMs: Long): PbMessage? {
        val end = System.currentTimeMillis() + timeoutMs
        val skipped = ArrayList<Triple<Int, Int, PbMessage>>()
        try {
            while (true) {
                if (dead) return null
                val left = end - System.currentTimeMillis()
                if (left <= 0) return null
                val m = inbox.poll(left, TimeUnit.MILLISECONDS) ?: return null
                if (m === POISON) return null
                if (m.first == type && m.second == subtype) return m.third
                skipped.add(m)
            }
        } finally {
            // Giữ lại các lệnh khác cho lần chờ sau
            for (m in skipped) inbox.put(m)
        }
    }

    override fun sendData(chunk: ByteArray): Int {
        acks.remove(session.nextSeq) // bỏ xác nhận cũ trùng số (số thứ tự quay vòng 0..255)
        return session.sendData(chunk)
    }

    override fun awaitAck(seq: Int, timeoutMs: Long): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        synchronized(ackLock) {
            while (!acks.contains(seq)) {
                if (dead) return false
                val left = end - System.currentTimeMillis()
                if (left <= 0) return false
                ackLock.wait(left)
            }
            acks.remove(seq)
            return true
        }
    }

    override fun log(msg: String) = logger(msg)

    private companion object {
        val POISON = Triple(-1, -1, PbMessage(emptyMap()))
    }
}
