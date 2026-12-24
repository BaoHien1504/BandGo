package com.jun.bandnav.band

/**
 * Cài / chọn / xóa mặt đồng hồ qua kết nối trực tiếp (lệnh loại 4, theo Gadgetbridge XiaomiWatchfaceService).
 *
 *   4/0 danh sách:  Watchface(6).watchfaceList(1).watchface[](1){id 1, name 2, active 3, canDelete 4}
 *   4/1 đặt mặt:    Watchface(6).watchfaceId(2)
 *   4/2 xóa:        Watchface(6).watchfaceId(2)
 *   4/4 xin cài:    Watchface(6).watchfaceInstallStart(6){id 1, size 2} → trả installStatus(5): 0 ok, 2 đã có
 *   rồi gửi file loại 16 qua luồng data upload.
 */
object WatchfaceInstaller {
    const val TYPE = 4
    const val LIST = 0
    const val SET = 1
    const val DELETE = 2
    const val INSTALL = 4
    const val UPLOAD_KIND_WATCHFACE = 16
    private const val FIELD = 6

    data class Face(val id: String, val name: String, val active: Boolean, val canDelete: Boolean)

    fun list(io: BandIo): List<Face>? {
        io.command(TYPE, LIST)
        val res = io.await(TYPE, LIST, 6000) ?: return null
        val list = res.message(FIELD)?.message(1) ?: return emptyList()
        return list.all(1).map {
            val m = Pb.parse(it)
            Face(m.string(1).orEmpty(), m.string(2).orEmpty(), (m.uint(3) ?: 0L) != 0L, (m.uint(4) ?: 0L) != 0L)
        }
    }

    fun set(io: BandIo, id: String): Boolean {
        io.command(TYPE, SET) { message(FIELD, PbWriter().string(2, id)) }
        val res = io.await(TYPE, SET, 5000)
        return res != null
    }

    fun delete(io: BandIo, id: String): Boolean {
        io.command(TYPE, DELETE) { message(FIELD, PbWriter().string(2, id)) }
        return io.await(TYPE, DELETE, 5000) != null
    }

    /** @return null nếu cài xong, ngược lại là thông báo lỗi. */
    fun install(io: BandIo, face: ByteArray, progress: (Int) -> Unit): String? {
        val id = FacePacker.faceIdOf(face)
        io.log("→ Xin cài mặt đồng hồ $id (${face.size / 1024} KB)")
        io.command(TYPE, INSTALL) {
            message(FIELD, PbWriter().message(6, PbWriter().string(1, id).uint(2, face.size)))
        }
        val start = io.await(TYPE, INSTALL, 10_000) ?: return "Band không trả lời yêu cầu cài mặt đồng hồ"
        val status = start.message(FIELD)?.uint(5) ?: 0L
        if (status == 2L) return "Mặt đồng hồ $id đã có trên band"
        if (status != 0L) return "Band từ chối cài mặt đồng hồ (mã $status)"
        io.log("← Band đồng ý cài mặt đồng hồ")
        DataUpload.upload(io, UPLOAD_KIND_WATCHFACE, face, progress)?.let { return it }
        // Band có thể gửi 4/5 (install finish); không bắt buộc
        io.await(TYPE, 5, 3000)?.let { io.log("← Band báo cài mặt đồng hồ xong") }
        return null
    }
}
