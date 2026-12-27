package com.jun.bandnav.band

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Build
import android.os.SystemClock
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Kết nối trực tiếp tới band qua Bluetooth classic (SPP), chạy song song với Mi Fitness.
 * Mỗi lần dùng: mở kết nối -> xác thực -> làm việc -> đóng ngay, để giữ thời gian
 * hai app cùng nói chuyện với band ngắn nhất có thể.
 */
object BandLink {
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
    private val busy = AtomicBoolean(false)

    data class BandInfo(
        val model: String? = null,
        val firmware: String? = null,
        val serialTail: String? = null,
        val battery: Int? = null,
        val protocol: Int = 0,
        val millis: Long = 0,
    )

    sealed class Result<out T> {
        data class Ok<T>(val value: T) : Result<T>()
        data class Error(val message: String) : Result<Nothing>()
    }

    /** Kiểm tra kết nối: xác thực rồi đọc thông tin, pin. */
    fun testConnection(
        ctx: Context, mac: String, keyHex: String,
        log: (String) -> Unit, done: (Result<BandInfo>) -> Unit,
    ) = runAsync(ctx, mac, keyHex, log, done, last = true) { io, started, protocol ->
        var info = BandInfo(protocol = protocol)
        io.command(2, 2)
        io.await(2, 2, 4000)?.message(4)?.message(3)?.let { di ->
            info = info.copy(model = di.string(4), firmware = di.string(2), serialTail = di.string(1)?.takeLast(4))
            log("← Band: ${di.string(4)} · firmware ${di.string(2)}")
        }
        io.command(2, 1)
        io.await(2, 1, 4000)?.message(4)?.message(2)?.message(1)?.uint(1)?.toInt()?.let { level ->
            info = info.copy(battery = level)
            log("← Pin: $level%")
        }
        WatchfaceInstaller.list(io)?.let { faces ->
            log("← Band có ${faces.size} mặt đồng hồ, đang dùng: ${faces.firstOrNull { it.active }?.name ?: "?"}")
        }
        Result.Ok(info.copy(millis = SystemClock.elapsedRealtime() - started))
    }

    /**
     * Thử lần lượt từng khóa với band. Kết quả: thứ tự của khóa đúng, hoặc -1 nếu band không nhận khóa nào.
     * Lỗi khác (Bluetooth tắt, band ở xa…) thì dừng luôn, vì thử tiếp cũng không biết được gì.
     */
    fun tryKeys(ctx: Context, mac: String, keys: List<String>, log: (String) -> Unit, progress: (Int) -> Unit, done: (Result<Int>) -> Unit) {
        if (!busy.compareAndSet(false, true)) { done(Result.Error("Đang có một kết nối khác")); return }
        Thread({
            val r: Result<Int> = try {
                var found: Result<Int> = Result.Ok(-1)
                for ((i, hex) in keys.withIndex()) {
                    val key = XiaomiCrypto.parseKey(hex) ?: continue
                    if (i > 0) Thread.sleep(600)
                    progress(i)
                    log("Thử khóa ${i + 1}/${keys.size}")
                    val one = withSession(ctx, mac, key, log, true) { _, _, _ -> Result.Ok(Unit) }
                    if (one is Result.Ok) { found = Result.Ok(i); break }
                    val why = (one as Result.Error).message
                    if (why != XiaomiSession.WRONG_KEY) { found = Result.Error(why); break }
                }
                found
            } catch (e: Throwable) {
                Result.Error(e.message ?: e.javaClass.simpleName)
            } finally {
                busy.set(false)
            }
            when {
                r is Result.Error -> log("✗ ${r.message}")
                r is Result.Ok && r.value < 0 -> log("✗ Không khóa nào trong file mở được band này")
            }
            done(r)
        }, "BandLink-keys").start()
    }

    /** Kết quả gửi mặt đồng hồ: id mặt vừa cài, id mặt người dùng đang dùng trước đó, thời gian. */
    data class FaceResult(val installedId: String, val previousActive: String?, val ms: Long)

    /**
     * Cài mặt đồng hồ dẫn đường rồi đặt làm mặt hiện tại.
     * Xóa các mặt dẫn đường cũ (id bắt đầu bằng [navPrefix]) trừ mặt vừa cài.
     */
    fun sendNavFace(
        ctx: Context, mac: String, keyHex: String, face: ByteArray, navPrefix: String,
        log: (String) -> Unit, progress: (Int) -> Unit,
        buzz: LongArray? = null, onBuzz: () -> Unit = {}, done: (Result<FaceResult>) -> Unit,
    ) = runAsync(ctx, mac, keyHex, log, done) { io, _, _ ->
        val t0 = System.currentTimeMillis()
        val id = FacePacker.faceIdOf(face)
        // Rung sau khi đã đổi mặt: nhìn xuống là thấy ngay chỉ dẫn mới
        fun ring() { if (buzz != null && io.alive) { onBuzz(); BandBuzz.send(io, buzz) } }
        val before = WatchfaceInstaller.list(io)
        if (before == null) log("Band không trả danh sách mặt đồng hồ")
        else log("← Band có ${before.size} mặt đồng hồ, đang dùng: ${before.firstOrNull { it.active }?.let { "${it.name} (${it.id})" } ?: "?"}")
        val prevActive = before?.firstOrNull { it.active }?.id
        // Mặt cùng id còn trên band (lần thử trước) thì xóa trước, trừ khi đang dùng
        if (before?.any { it.id == id } == true) {
            // Lần trước đã cài và chuyển xong rồi mới mất kết nối: coi như đã gửi
            if (prevActive == id) {
                log("Mặt $id đã cài và đang hiện từ lần gửi trước")
                ring()
                return@runAsync Result.Ok(FaceResult(id, null, System.currentTimeMillis() - t0))
            }
            WatchfaceInstaller.delete(io, id)
            log("→ Xóa mặt cũ cùng mã $id")
        }
        WatchfaceInstaller.install(io, face, progress)?.let { return@runAsync Result.Error(it) }
        val setOk = WatchfaceInstaller.set(io, id)
        log(if (setOk) "← Đã chuyển sang mặt dẫn đường" else "Band không xác nhận chuyển mặt (có thể vẫn đã chuyển)")
        ring()
        if (!io.alive) {
            val ms = System.currentTimeMillis() - t0
            log("Band ngắt kết nối sau khi chuyển mặt; mặt cũ sẽ được dọn ở lần gửi sau ($ms ms)")
            return@runAsync Result.Ok(FaceResult(id, prevActive, ms))
        }
        // Dọn các mặt dẫn đường cũ khác
        before?.filter { it.id.startsWith(navPrefix) && it.id != id && (setOk || it.id != prevActive) }?.forEach {
            WatchfaceInstaller.delete(io, it.id)
            log("→ Xóa mặt dẫn đường cũ ${it.id}")
        }
        val ms = System.currentTimeMillis() - t0
        log("✓ Gửi mặt dẫn đường xong ($ms ms)")
        Result.Ok(FaceResult(id, prevActive, ms))
    }

    /** Chỉ bảo band rung, không đổi gì trên màn hình. [pattern] xem [BandBuzz.send]; null: chỉ bảo ngừng rung. */
    fun buzz(
        ctx: Context, mac: String, keyHex: String, pattern: LongArray?, last: Boolean,
        log: (String) -> Unit, done: (Result<Unit>) -> Unit,
    ) = runAsync(ctx, mac, keyHex, log, done, last = last) { io, _, _ ->
        if (pattern != null) BandBuzz.send(io, pattern) else BandBuzz.stop(io)
        if (BandBuzz.needStop) Result.Error("Mất kết nối lúc band đang rung") else Result.Ok(Unit)
    }

    /** Trả lại mặt đồng hồ cũ và xóa mọi mặt dẫn đường. */
    fun restoreFace(
        ctx: Context, mac: String, keyHex: String, restoreId: String?, navPrefix: String,
        log: (String) -> Unit, done: (Result<Int>) -> Unit,
    ) = runAsync(ctx, mac, keyHex, log, done, last = true) { io, _, _ ->
        val faces = WatchfaceInstaller.list(io) ?: return@runAsync Result.Error("Band không trả danh sách mặt đồng hồ")
        val target = restoreId?.takeIf { id -> faces.any { it.id == id } }
            ?: faces.firstOrNull { !it.id.startsWith(navPrefix) }?.id
        if (target != null && faces.any { it.active && it.id.startsWith(navPrefix) }) {
            WatchfaceInstaller.set(io, target)
            log("→ Chuyển về mặt ${faces.first { it.id == target }.name}")
        }
        var n = 0
        faces.filter { it.id.startsWith(navPrefix) }.forEach {
            if (WatchfaceInstaller.delete(io, it.id)) n++
            log("→ Xóa mặt dẫn đường ${it.id}")
        }
        // Tiện lúc đang kết nối thì đọc pin luôn, khỏi mở thêm một kết nối khi mở app
        io.command(2, 1)
        io.await(2, 1, 1500)?.message(4)?.message(2)?.message(1)?.uint(1)?.toInt()?.let { level ->
            log("← Pin: $level%")
            val p = com.jun.bandnav.Prefs(ctx)
            val old = p.lastBandInfo.split("|")
            p.lastBandInfo = listOf(old.getOrElse(0) { "" }, old.getOrElse(1) { "" }, level.toString(), old.getOrElse(3) { "" }, System.currentTimeMillis().toString()).joinToString("|")
        }
        Result.Ok(n)
    }

    /** @param last lần kết nối cuối của một đợt: báo band đóng phiên rồi mới ngắt, để Mi Fitness nối lại dễ hơn. */
    private fun <T> runAsync(
        ctx: Context, mac: String, keyHex: String, log: (String) -> Unit, done: (Result<T>) -> Unit, last: Boolean = false,
        work: (SessionIo, Long, Int) -> Result<T>,
    ) {
        val key = XiaomiCrypto.parseKey(keyHex)
        if (key == null) { done(Result.Error("Auth key phải gồm 32 ký tự 0-9, a-f")); return }
        if (!busy.compareAndSet(false, true)) { done(Result.Error("Đang có một kết nối khác")); return }
        Thread({
            try {
                done(withSession(ctx, mac, key, log, last, work))
            } catch (e: Throwable) {
                log("✗ Lỗi: ${e.message ?: e.javaClass.simpleName}")
                done(Result.Error(e.message ?: e.javaClass.simpleName))
            } finally {
                busy.set(false)
            }
        }, "BandLink").start()
    }

    @SuppressLint("MissingPermission")
    private fun <T> withSession(
        ctx: Context, mac: String, key: ByteArray, log: (String) -> Unit, last: Boolean,
        work: (SessionIo, Long, Int) -> Result<T>,
    ): Result<T> {
        val started = SystemClock.elapsedRealtime()
        val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
            ?: return Result.Error("Máy không có Bluetooth")
        if (!adapter.isEnabled) return Result.Error("Bluetooth đang tắt")
        val device = try { adapter.getRemoteDevice(mac.uppercase(Locale.ROOT)) } catch (e: IllegalArgumentException) {
            return Result.Error("Địa chỉ band không hợp lệ")
        }
        log("Kết nối tới ${device.name ?: mac} …")
        val socket = openSocket(device, log) ?: return Result.Error(
            "Không mở được kết nối SPP. Band có thể chỉ cho một app kết nối cùng lúc.",
        )
        val closed = AtomicBoolean(false)
        try {
            val out = socket.outputStream
            val input = socket.inputStream
            val io = SessionIo(log)
            val session = XiaomiSession(
                secretKey = key,
                phoneModel = Build.MODEL ?: "Android",
                phoneApi = Build.VERSION.SDK_INT,
                region = Locale.getDefault().language.take(2).uppercase(Locale.ROOT).ifBlank { "EN" },
                send = { bytes -> synchronized(out) { out.write(bytes); out.flush() } },
                log = log,
                listener = io,
            )
            io.session = session

            val reader = Thread({
                val buf = ByteArray(8192)
                try {
                    while (!closed.get()) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n > 0) session.feed(buf.copyOf(n))
                    }
                } catch (e: IOException) {
                    if (!closed.get()) log("Kết nối bị ngắt: ${e.message}")
                } catch (e: Exception) {
                    // Gói dữ liệu hỏng: coi như mất kết nối, đừng để app văng
                    if (!closed.get()) log("Band gửi dữ liệu không đọc được: ${e.javaClass.simpleName}")
                }
                if (!closed.get()) io.failNow("Band ngắt kết nối")
            }, "BandLink-read")
            reader.isDaemon = true
            reader.start()

            session.start()
            val versionDeadline = SystemClock.elapsedRealtime() + 4000
            while (io.alive && session.state == XiaomiSession.State.WAIT_VERSION && SystemClock.elapsedRealtime() < versionDeadline) {
                Thread.sleep(50)
            }
            // Band ngắt ngay sau khi mở: báo lỗi luôn, đừng chờ hết 4 giây rồi thử giao thức cũ
            if (!io.alive) return Result.Error("Band ngắt kết nối ngay khi vừa mở, thử lại nhé")
            session.onVersionTimeout()

            val auth = io.awaitAuth(12_000)
                ?: return Result.Error("Hết thời gian chờ band xác thực (trạng thái: ${session.state})")
            if (!auth.first) return Result.Error(auth.second)
            val result = work(io, started, session.protocolVersion)
            if (last && io.alive) try {
                if (session.stopSession()) {
                    val end = SystemClock.elapsedRealtime() + 700
                    while (!session.stopped && io.alive && SystemClock.elapsedRealtime() < end) Thread.sleep(20)
                }
            } catch (_: IOException) {}
            return result
        } finally {
            closed.set(true)
            try { socket.close() } catch (_: IOException) {}
            log("Đã đóng kết nối (${SystemClock.elapsedRealtime() - started} ms)")
        }
    }

    @SuppressLint("MissingPermission")
    private fun openSocket(device: BluetoothDevice, log: (String) -> Unit): BluetoothSocket? {
        val insecure = Triple<String, Boolean, () -> BluetoothSocket>("SPP không bảo mật", false) { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) }
        val secure = Triple<String, Boolean, () -> BluetoothSocket>("SPP bảo mật", true) { device.createRfcommSocketToServiceRecord(SPP_UUID) }
        // Nhật ký thật: lần mở đầu thường hỏng dù chọn kiểu nào (nhiều khả năng do Mi Fitness đang giữ kênh), lần hai thì được.
        // Nhớ kiểu của lần trước không giúp gì, nên giữ một thứ tự cố định và ghi thời gian để đo.
        for ((name, _, make) in listOf(insecure, secure)) {
            val t0 = SystemClock.elapsedRealtime()
            val s = try { make() } catch (e: Exception) { log("$name: không tạo được socket (${e.message})"); continue }
            try {
                s.connect()
                log("✓ Đã mở kết nối ($name, ${SystemClock.elapsedRealtime() - t0} ms)")
                return s
            } catch (e: IOException) {
                log("$name chưa được sau ${SystemClock.elapsedRealtime() - t0} ms: ${e.message}")
                try { s.close() } catch (_: IOException) {}
            }
        }
        return null
    }
}
