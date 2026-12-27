package com.jun.bandnav

import java.util.concurrent.atomic.AtomicReference

/**
 * Chỗ chờ gửi lên band, chỉ giữ việc mới nhất. Việc bị thay mà còn lần báo rung chưa làm thì chuyển lần báo đó
 * cho việc mới, để một cập nhật bình thường không làm mất báo rẽ hay báo camera.
 * @param alive lần báo còn đúng lúc không (đã qua ngã rẽ hay qua camera thì thôi).
 */
internal class JobBox<A : Any>(private val alive: (A) -> Boolean) {
    private class Job<A>(val alert: A?, val run: (A?) -> Unit)

    private val ref = AtomicReference<Job<A>?>(null)

    /** Có việc đang chờ. */
    val waiting: Boolean get() = ref.get() != null

    /** @return true nếu trước đó chưa có việc nào chờ (cần đánh thức luồng gửi). */
    fun put(alert: A?, run: (A?) -> Unit): Boolean {
        while (true) {
            val old = ref.get()
            val job = Job(alert ?: old?.alert?.takeIf(alive), run)
            if (ref.compareAndSet(old, job)) return old == null
        }
    }

    /** Làm việc đang chờ. @return false nếu không có việc nào. */
    fun runNext(): Boolean {
        val j = ref.getAndSet(null) ?: return false
        j.run(j.alert)
        return true
    }

    fun clear() { ref.set(null) }
}
